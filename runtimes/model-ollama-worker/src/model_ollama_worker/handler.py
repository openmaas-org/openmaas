# AI-MaaS - AI Model as a Service Platform
# Copyright (c) 2026 清如许 <solomonxu@163.com>
# SPDX-License-Identifier: Apache-2.0

"""TASK_ASSIGN(serveSpec) 处理：下载 HF 模型 → Ollama 导入/转换 → 启动 OpenAI 兼容服务。"""

from __future__ import annotations

import asyncio
import logging
import os
import shutil
from pathlib import Path
from uuid import uuid4
from typing import Any

from maas_runtime.gpu_lease import GpuLease, GpuLeaseClient
from maas_runtime.gpu_telemetry import GpuTelemetryClient
from maas_runtime.idle_ttl import resolve_idle_ttl
from maas_runtime.model_budget import estimate_model_budget_mb
from maas_runtime import model_cache_metrics
from maas_runtime.minio_fetcher import MinioFetcher
from maas_runtime.model_cache import ModelCache

from maas_runtime.protocol import ErrorCode, RunningTask, WsPayloads
from model_ollama_worker import ollama_metrics
from model_ollama_worker.runtime import build_runtime
from model_ollama_worker.server import OpenAIServer
from model_ollama_worker.settings import ServerSettings

logger = logging.getLogger(__name__)


class ServeTaskHandler:
    """推理任务处理器：接口与 M0 mock 版保持一致（WS + OpenAI 兼容 HTTP）。"""

    def __init__(self, connector: Any, settings: ServerSettings) -> None:
        self._connector = connector
        self._settings = settings
        self._fetcher = MinioFetcher(
            settings.minio_endpoint, settings.minio_access_key,
            settings.minio_secret_key, settings.minio_secure)
        self._cache = ModelCache(settings.models_cache, self._fetcher, settings.tenant_id)
        self._cache_leases: dict[str, list[Path]] = {}
        self._servers: dict[str, OpenAIServer] = {}
        self._runtimes: dict[str, Any] = {}
        self._gpu_lease = GpuLeaseClient(
            base_url=settings.gpu_governor_uri,
            tenant_id=settings.tenant_id,
            worker_id=settings.node_id,
            internal_token=os.getenv("MAAS_INTERNAL_TOKEN", ""),
            max_wait_ms=settings.gpu_lease_max_wait_ms,
            poll_ms=settings.gpu_lease_poll_ms,
            enabled=settings.gpu_lease_enabled,
            node_id=settings.gpu_node_id,
        )
        self._gpu_leases: dict[str, GpuLease] = {}
        self._gpu_base_lease: GpuLease | None = None
        self._task_tenants: dict[str, int] = {}
        self._telemetry = (GpuTelemetryClient(
            settings.gpu_governor_uri, settings.tenant_id, settings.node_id,
            os.getenv("MAAS_COMPONENT_ID", settings.node_id),
            os.getenv("MAAS_INTERNAL_TOKEN", ""))
            if settings.gpu_telemetry_enabled else None)
        self._ollama_models: dict[str, str] = {}
        self._ollama_loading: set[str] = set()
        self._ollama_unexpected: dict[str, int] = {}
        self._idle_ttl_s = float(settings.ollama_idle_ttl_s or 0)
        self._idle_task: asyncio.Task | None = None
        self._ollama_guard = build_runtime(
            settings.mode, settings.ollama_url, settings.ollama_model,
            settings.max_new_tokens, settings.ollama_think)

    def _record_event(self, event_type: str, reason: str,
                      detail: dict | None = None, tenant_id: int | None = None) -> None:
        """尽力上报 GPU 事件；租户为空时使用 worker 默认租户。"""
        if self._telemetry is not None:
            self._telemetry.record_event(event_type, reason, detail, tenant_id=tenant_id)

    def record_cache_eviction(self, reason: str, entries: int, reclaimed: int) -> None:
        """GC 淘汰后上报事件（由 GC 线程直接调用）。"""
        if self._telemetry is not None:
            self._telemetry.record_event(
                "cache_eviction", f"gc_{reason}",
                {"entries": int(entries), "reclaimedBytes": int(reclaimed)})

    def report_worker_stats(self) -> None:
        """上报 worker 累计计数快照（同步，供线程池调用）。"""
        if self._telemetry is None:
            return
        cache = model_cache_metrics.snapshot()
        ollama = ollama_metrics.snapshot()
        self._telemetry.report_stats({
            "resident_endpoints": len(self._servers),
            "cache_hits": cache["hits"], "cache_misses": cache["misses"],
            "cache_evictions": cache["evictions"],
            "idle_unloads": ollama["idle_unloads"],
            "guard_unloads": ollama["guard_unloads"],
        })

    async def on_assign(self, ctx: Any) -> None:
        """受理部署任务；重复 taskId 拒绝。"""
        spec = WsPayloads.ServeSpec.model_validate(ctx.spec)
        self._idle_ttl_s = resolve_idle_ttl(spec.idleTtlSeconds, self._idle_ttl_s)
        logger.info(
            "[SERVER TASK ASSIGN] taskId=%s engine=%s modelUri=%s adapterUri=%s port=%s",
            ctx.task_id, spec.engine, spec.modelUri,
            getattr(spec, "adapterUri", None), spec.port)
        if ctx.task_id in self._servers:
            await self._connector.report_ack(ctx.task_id, False, "already running")
            return
        active = len(self._servers) + len(self._runtimes) + len(self._ollama_loading)
        if active >= max(1, self._settings.ollama_max_active_endpoints):
            await self._connector.report_ack(ctx.task_id, False, "busy: one active ollama endpoint per worker")
            return
        await self._connector.report_ack(ctx.task_id, True)
        self._task_tenants[ctx.task_id] = int(getattr(ctx, "tenant_id", 0) or 0)
        asyncio.create_task(self._execute(ctx, spec))

    async def ensure_worker_base_lease(self) -> None:
        """申请 Ollama 进程基础租约。"""
        if (self._gpu_base_lease is not None or not self._settings.gpu_lease_enabled
                or self._settings.mode == "dry_run"):
            return
        self._gpu_base_lease = await asyncio.to_thread(
            self._gpu_lease.acquire, f"worker-base:model-ollama-worker:{self._settings.node_id}",
            self._settings.gpu_base_mb, "model-ollama-worker", priority=20,
            ttl_seconds=self._settings.gpu_lease_ttl_s, lease_type="WORKER_BASE")
        logger.info("[OLLAMA WORKER GPU LEASE] base acquired leaseId=%s",
                    getattr(self._gpu_base_lease, "id", "?"))

    async def release_all_leases(self) -> None:
        """释放所有 endpoint 模型与缓存租约。"""
        for task_id in list(self._gpu_leases):
            await self._release_model_lease(task_id, "shutdown")
        for task_id in list(self._cache_leases):
            await self._release_cache_leases(task_id)

    async def release_worker_base_lease(self) -> None:
        """释放 Ollama 进程基础租约。"""
        lease = self._gpu_base_lease
        self._gpu_base_lease = None
        if lease is not None:
            await asyncio.to_thread(self._gpu_lease.release, lease, "shutdown")

    async def heartbeat_gpu_leases(self) -> None:
        """续租基础与 endpoint 模型租约。"""
        leases = list(self._gpu_leases.values())
        if self._gpu_base_lease is not None:
            leases.append(self._gpu_base_lease)
        for lease in leases:
            await asyncio.to_thread(
                self._gpu_lease.heartbeat, lease, self._settings.gpu_lease_ttl_s)

    @property
    def cache(self) -> ModelCache:
        """共享模型缓存。"""
        return self._cache

    def protected_cache_paths(self) -> set[str]:
        """当前活跃 endpoint 持有的缓存路径。"""
        return {str(path) for paths in self._cache_leases.values() for path in paths}

    def is_loading(self) -> bool:
        """是否正在下载/转换/加载。"""
        return bool(self._ollama_loading)

    async def heartbeat_cache_leases(self) -> None:
        """续租 endpoint 缓存 lease。"""
        for task_id, paths in list(self._cache_leases.items()):
            for path in paths:
                await asyncio.to_thread(
                    self._cache.renew_lease, path, self._settings.node_id,
                    task_id=task_id, ttl_seconds=self._settings.model_cache_lease_ttl_s)

    async def cleanup_views(self) -> None:
        """启动时清理上次进程遗留的 endpoint 视图目录；共享缓存保留。"""
        root = Path(self._settings.models_cache) / "views"
        if root.exists():
            await asyncio.to_thread(shutil.rmtree, root, True)
            logger.info("[MODEL CACHE] view cleanup root=%s", root)

    def _view_path(self, task_id: str, kind: str) -> Path:
        """endpoint 使用的无元数据硬链接视图目录。"""
        return Path(self._settings.models_cache) / "views" / str(self._settings.tenant_id) / task_id / kind

    def _make_view(self, task_id: str, kind: str, cache_path: str) -> str:
        """从缓存生成 Ollama 可读取目录；缓存元数据文件不能进入 Modelfile。"""
        source = Path(cache_path)
        if not source.is_dir():
            return cache_path
        target = self._view_path(task_id, kind)
        self._cache.link_view(source, target)
        return str(target)

    def _cleanup_workspace(self, task_id: str) -> None:
        """删除 endpoint 的硬链接视图目录；共享缓存保留。"""
        root = Path(self._settings.models_cache) / "views" / str(self._settings.tenant_id)
        shutil.rmtree(root / task_id, ignore_errors=True)
        try:
            root.rmdir()
        except OSError:
            pass

    async def _acquire_cache_leases(self, task_id: str, paths: list[str]) -> None:
        """保护正在服务的缓存条目；GC 不会删除活跃缓存。"""
        leased = [Path(path) for path in paths if path]
        for path in leased:
            await asyncio.to_thread(
                self._cache.acquire_lease, path, self._settings.node_id,
                task_id=task_id, ttl_seconds=self._settings.model_cache_lease_ttl_s)
        if leased:
            self._cache_leases[task_id] = leased

    async def _release_cache_leases(self, task_id: str) -> None:
        """释放 endpoint 缓存 lease。"""
        paths = self._cache_leases.pop(task_id, [])
        for path in paths:
            try:
                await asyncio.to_thread(self._cache.release_lease, path, self._settings.node_id)
            except Exception:  # noqa: BLE001 - GC 由 TTL 兜底
                logger.warning("[MODEL CACHE LEASE] release failed taskId=%s path=%s",
                               task_id, path)

    async def guard_ollama_models(self) -> None:
        """巡检 Ollama 驻留模型：卸载未经 Ollama worker 管理的模型。"""
        if (not self._settings.ollama_guard_enabled or self._settings.mode == "dry_run"
                or self._ollama_loading):
            return
        loaded = await asyncio.to_thread(self._ollama_guard.loaded_models)
        expected = {_normalize_model(name) for name in self._ollama_models.values()}
        for raw in loaded:
            name = _normalize_model(raw)
            if not name or name in expected:
                self._ollama_unexpected.pop(name, None)
                continue
            count = self._ollama_unexpected.get(name, 0) + 1
            self._ollama_unexpected[name] = count
            if count < max(1, int(self._settings.ollama_guard_grace_checks)):
                continue
            await asyncio.to_thread(self._ollama_guard.unload_model, raw)
            self._ollama_unexpected.pop(name, None)
            ollama_metrics.inc_guard_unload(self._settings.node_id)
            await asyncio.to_thread(self._record_event, "guard_unload",
                                    f"unmanaged model={name}", {"model": name})
            logger.warning("[OLLAMA GUARD] unloaded unmanaged model=%s", name)

    async def on_cancel(self, task_id: str, reason: str) -> None:
        """停止 HTTP 服务并释放模型驻留。"""
        server = self._servers.pop(task_id, None)
        runtime = self._runtimes.pop(task_id, None)
        observed_mb = runtime.loaded_size_mb() if runtime is not None else None
        self._cancel_idle_watch()
        if server is not None:
            logger.info("[SERVER TASK CANCEL] taskId=%s reason=%s", task_id, reason)
            await asyncio.to_thread(server.stop)
        try:
            if runtime is not None:
                await asyncio.to_thread(runtime.unload)
        finally:
            self._ollama_models.pop(task_id, None)
            self._ollama_loading.discard(task_id)
            self._task_tenants.pop(task_id, None)
            ollama_metrics.clear_idle(self._settings.node_id, task_id)
            await self._release_model_lease(task_id, "cancelled", observed_mb)
            await self._release_cache_leases(task_id)
            self._cleanup_workspace(task_id)
            try:
                await self._connector.report_result(task_id, "cancelled")
            except Exception:  # noqa: BLE001 - 停止主流程已尽力完成
                logger.warning("[SERVER TASK CANCEL] report cancelled failed taskId=%s", task_id)

    def running_tasks(self) -> list[RunningTask]:
        """在途任务快照。"""
        return [RunningTask(taskId=task_id, status="running", progress=100)
                for task_id in self._servers]

    def node_status_tasks(self) -> list[Any]:
        """向 scheduler 上报当前驻留 endpoint，支撑 GPU 可见性。"""
        from datetime import datetime, timezone

        now = datetime.now(timezone.utc).isoformat()
        return [
            WsPayloads.GpuTaskUsage(
                taskId=task_id, runtimeType=_runtime_type(), gpuIndex=0,
                lastActiveAt=now)
            for task_id in self._servers
        ]

    def _cancel_idle_watch(self) -> None:
        task = self._idle_task
        self._idle_task = None
        if task is not None and not task.done():
            task.cancel()

    async def _idle_watch(self, task_id: str) -> None:
        """空闲超过 TTL 时卸载模型并释放租约，保留 endpoint 配置等待唤醒。"""
        interval = max(1.0, min(self._idle_ttl_s / 2, 30.0))
        try:
            while True:
                await asyncio.sleep(interval)
                server = self._servers.get(task_id)
                if server is None:
                    return
                if server.inflight > 0:
                    ollama_metrics.set_idle(self._settings.node_id, task_id, 0)
                    continue
                idle = server.idle_seconds()
                ollama_metrics.set_idle(self._settings.node_id, task_id, idle)
                if idle >= self._idle_ttl_s:
                    await self._idle_unload(task_id)
                    return
        except asyncio.CancelledError:
            return

    async def _idle_unload(self, task_id: str) -> None:
        """空闲卸载：停服务、释放 GPU/缓存租约、清理视图并置 cold。"""
        server = self._servers.pop(task_id, None)
        runtime = self._runtimes.pop(task_id, None)
        observed_mb = runtime.loaded_size_mb() if runtime is not None else None
        idle = round(server.idle_seconds(), 1) if server is not None else 0.0
        logger.info("[OLLAMA IDLE UNLOAD] taskId=%s idleSeconds=%s ttl=%ss",
                    task_id, idle, self._idle_ttl_s)
        if server is not None:
            await asyncio.to_thread(server.stop)
        if runtime is not None:
            try:
                await asyncio.to_thread(runtime.unload)
            except Exception as exc:  # noqa: BLE001 - 记录失败后保留原异常
                await asyncio.to_thread(
                    self._record_event, "idle_unload", f"failed: {exc}",
                    {"taskId": task_id, "result": "failed"},
                    self._task_tenants.get(task_id))
                raise
        await self._release_model_lease(task_id, "idle_ttl", observed_mb)
        await self._release_cache_leases(task_id)
        self._ollama_models.pop(task_id, None)
        self._ollama_loading.discard(task_id)
        self._cleanup_workspace(task_id)
        self._idle_task = None
        ollama_metrics.clear_idle(self._settings.node_id, task_id)
        ollama_metrics.inc_idle_unload(self._settings.node_id)
        await asyncio.to_thread(
            self._record_event, "idle_unload", "idle_ttl",
            {"taskId": task_id, "idleSeconds": idle, "observedMb": observed_mb},
            self._task_tenants.pop(task_id, None))
        try:
            await self._connector.report_result(task_id, "cancelled")
        except Exception:  # noqa: BLE001 - 已尽力释放，由 serving 对账兜底
            logger.warning("[OLLAMA IDLE UNLOAD] report failed taskId=%s", task_id)
        logger.info("[OLLAMA IDLE UNLOAD] taskId=%s status=cold", task_id)

    async def _execute(self, ctx: Any, spec: WsPayloads.ServeSpec) -> None:
        """下载（基座/适配器）→ Ollama 导入（HF→GGUF）→ 启动服务 → 上报 endpointUrl。"""
        runtime = None
        try:
            self._ollama_loading.add(ctx.task_id)
            explicit_mb = int(spec.gpuMemoryMb or 0)
            required_mb = explicit_mb if explicit_mb > 0 else None
            # 手动预算可提前拒绝，避免无谓下载；自动预算需先拿到本地模型体积。
            if required_mb and self._settings.mode != "dry_run" and self._settings.gpu_lease_enabled:
                await self._preflight(required_mb)
            await self._connector.report_progress(ctx.task_id, "downloading", 10, step=1, total_steps=4)
            base_ref, adapter_ref = await self._prepare_models(ctx, spec)
            budget_source = "explicit" if required_mb else "auto"
            if required_mb is None:
                required_mb = estimate_model_budget_mb(
                    base_ref, adapter_ref, self._settings.gpu_model_mb)
            logger.info("[OLLAMA BUDGET] taskId=%s source=%s requiredMb=%s",
                        ctx.task_id, budget_source, required_mb)
            if (self._settings.mode != "dry_run" and self._settings.gpu_lease_enabled
                    and budget_source == "auto"):
                await self._preflight(required_mb)
            if self._settings.mode != "dry_run":
                await self._acquire_cache_leases(ctx.task_id, [base_ref or "", adapter_ref or ""])
                if base_ref:
                    await asyncio.to_thread(self._make_view, ctx.task_id, "base", base_ref)
                    base_ref = str(self._view_path(ctx.task_id, "base"))
                if adapter_ref:
                    await asyncio.to_thread(self._make_view, ctx.task_id, "adapter", adapter_ref)
                    adapter_ref = str(self._view_path(ctx.task_id, "adapter"))
            await self._connector.report_progress(ctx.task_id, "converting", 50, step=2, total_steps=4)
            if self._settings.mode != "dry_run" and self._settings.gpu_lease_enabled:
                # 每次激活使用独立 lease taskId，避免 idle 释放的 RELEASING 与唤醒复用冲突。
                lease_task_id = f"ollama:{ctx.task_id}:{uuid4().hex[:8]}"
                self._gpu_leases[ctx.task_id] = await asyncio.to_thread(
                    self._gpu_lease.acquire, lease_task_id,
                    required_mb, "ollama", priority=40,
                    ttl_seconds=self._settings.gpu_lease_ttl_s, lease_type="RESIDENCY",
                    max_wait_ms=self._settings.gpu_endpoint_max_wait_ms)
            runtime = build_runtime(self._settings.mode, self._settings.ollama_url,
                                    self._settings.ollama_model, self._settings.max_new_tokens,
                                    self._settings.ollama_think)
            self._runtimes[ctx.task_id] = runtime
            try:
                await asyncio.to_thread(runtime.load, base_ref, adapter_ref)
            finally:
                self._ollama_loading.discard(ctx.task_id)
            self._ollama_models[ctx.task_id] = runtime.model_name
            ollama_metrics.inc_activation(self._settings.node_id)
            await self._connector.report_progress(ctx.task_id, "starting", 90, step=3, total_steps=4)
            server = OpenAIServer(runtime, spec.port or self._settings.default_port)
            server.start()
            self._servers[ctx.task_id] = server
            if self._idle_ttl_s > 0:
                self._idle_task = asyncio.create_task(self._idle_watch(ctx.task_id))
            public_port = self._settings.advertise_port or server.port
            endpoint_url = f"http://{self._settings.advertise_host}:{public_port}/v1"
            await self._connector.report_result(
                ctx.task_id, "succeeded", output_uri=endpoint_url, size_bytes=0,
                metrics={"endpointUrl": endpoint_url, "engine": spec.engine,
                         "backend": "ollama", "mode": self._settings.mode,
                         "adapter": adapter_ref is not None,
                         "gpuBudgetMb": required_mb, "gpuBudgetSource": budget_source})
            logger.info("[SERVER REPORT RESULT] taskId=%s status=succeeded endpointUrl=%s mode=%s",
                        ctx.task_id, endpoint_url, self._settings.mode)
        except Exception as exc:  # noqa: BLE001 - 兜底为部署失败
            logger.error("[SERVER REPORT ERROR] taskId=%s errorCode=%s errorMessage=%s",
                         ctx.task_id, ErrorCode.INFERENCE_LOAD_FAILED, exc)
            self._runtimes.pop(ctx.task_id, None)
            self._ollama_models.pop(ctx.task_id, None)
            self._ollama_loading.discard(ctx.task_id)
            if runtime is not None:
                await asyncio.to_thread(runtime.unload)
            await self._release_model_lease(ctx.task_id, "load failed")
            await self._release_cache_leases(ctx.task_id)
            self._cleanup_workspace(ctx.task_id)
            self._task_tenants.pop(ctx.task_id, None)
            await self._connector.report_error(ctx.task_id, ErrorCode.INFERENCE_LOAD_FAILED, str(exc))

    async def _preflight(self, required_mb: int) -> None:
        """GPU 准入预检；不足时抛错。"""
        preflight = await asyncio.to_thread(
            self._gpu_lease.preflight, required_mb, "ollama")
        if not preflight.get("admitted"):
            raise RuntimeError(preflight.get("reason")
                               or "GPU 显存不足，无法加载 Ollama 端点")

    async def _release_model_lease(self, task_id: str, reason: str,
                                   observed_mb: int | None = None) -> None:
        """释放 endpoint 模型租约，并上报驻留大小观测值（可空）。"""
        lease = self._gpu_leases.pop(task_id, None)
        if lease is not None:
            await asyncio.to_thread(
                self._gpu_lease.release, lease, reason, observed_mb)

    async def _prepare_models(self, ctx: Any, spec: WsPayloads.ServeSpec) -> tuple[str, str | None]:
        """HF 模型下载到本地目录（基座 + 可选 LoRA 适配器）；非 s3 视为 Ollama 标签。"""
        adapter_uri = getattr(spec, "adapterUri", None)
        if self._settings.mode == "dry_run":
            return spec.modelUri, adapter_uri
        base_ref = await self._fetch_if_s3(
            ctx, spec.modelUri, "base", spec.modelChecksum)
        adapter_ref = await self._fetch_if_s3(
            ctx, adapter_uri, "lora", spec.modelChecksum, spec.adapterChecksum
        ) if adapter_uri else None
        return base_ref, adapter_ref

    async def _fetch_if_s3(self, ctx: Any, uri: str | None, kind: str,
                           checksum: str | None = None,
                           adapter_checksum: str | None = None) -> str | None:
        """s3:// 前缀进入共享 ModelCache；否则原样返回。"""
        if not uri or not uri.startswith("s3://"):
            return uri
        logger.info("[MODEL CACHE] fetch taskId=%s kind=%s uri=%s checksum=%s",
                    ctx.task_id, kind, uri, checksum)
        path = await asyncio.to_thread(
            self._cache.ensure, uri, kind,
            base_digest=checksum or None,
            adapter_digest=adapter_checksum or None)
        return str(path)


def _normalize_model(name: str) -> str:
    """模型名归一化：去除 :latest 后缀。"""
    value = (name or "").strip().lower()
    return value[:-7] if value.endswith(":latest") else value


def _runtime_type() -> Any:
    """运行时类型（兼容旧版本）。"""
    from maas_runtime.protocol import RuntimeType
    return RuntimeType.OLLAMA_WORKER
