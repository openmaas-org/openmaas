# AI-MaaS - AI Model as a Service Platform
# Copyright (c) 2026 清如许 <solomonxu@163.com>
# SPDX-License-Identifier: Apache-2.0

"""TASK_ASSIGN(serveSpec) 处理：本地化基模+LoRA → 加载后端 → 启动 OpenAI 兼容服务。

说明：
- 只接受平台下发的 baseModelUri / loraUri，禁止外部直接传 lora_path；
- 基模/适配器先从 MinIO 拉到本地缓存再加载；
- dry-run 不加载模型，直接启动 mock 服务并回显 spec。
"""

from __future__ import annotations

import asyncio
import logging
import os
import time
import traceback
from pathlib import Path
from typing import Any

from maas_runtime.device import DEVICE_DRY_RUN, DEVICE_GPU, resolve_device
from maas_runtime.gpu_lease import GpuLease, GpuLeaseClient
from maas_runtime.qos import QosClient, QosScope
from maas_runtime.gpu_telemetry import GpuTelemetryClient
from maas_runtime.idle_ttl import resolve_idle_ttl
from maas_runtime.model_budget import estimate_model_budget_mb
from maas_runtime import model_cache_metrics
from maas_runtime.protocol import ErrorCode, RunningTask, RuntimeType, WsPayloads
from inference_worker.backends import select_backend
from inference_worker.backends.base import LoadRequest
from inference_worker.fetcher import MinioFetcher
from inference_worker.loader import ModelLoader
from inference_worker.log_tailer import tail_child_logs
from inference_worker.openai_server import OpenAIServer
from inference_worker.service import InferenceService
from inference_worker.settings import InferenceSettings

logger = logging.getLogger(__name__)


class InferenceTaskHandler:
    """推理端点任务处理器（WS TASK_ASSIGN + 常驻 OpenAI 兼容 HTTP）。"""

    def __init__(self, connector: Any, settings: InferenceSettings,
                 server: OpenAIServer, metrics: Any = None,
                 telemetry: GpuTelemetryClient | None = None,
                 qos: QosClient | None = None) -> None:
        self._connector = connector
        self._settings = settings
        self._server = server
        self._metrics = metrics
        fetcher = MinioFetcher(settings.minio_endpoint, settings.minio_access_key,
                               settings.minio_secret_key, settings.minio_secure)
        self._loader = ModelLoader(fetcher, settings.models_cache, settings.tenant_id)
        self._running: set[str] = set()
        # 单 worker 一模型：加载中的任务也占用 worker，避免并发加载/显存竞争
        self._active_task: str | None = None
        self._cancelled: set[str] = set()
        self._service: InferenceService | None = None
        # M2：空闲卸载（0=禁用；可由策略覆盖）
        self._idle_ttl_s: float = float(settings.idle_ttl_s or 0.0)
        self._idle_task: asyncio.Task | None = None
        self._child_log_task: asyncio.Task | None = None
        self._lease_task: asyncio.Task | None = None
        self._lease_paths: list[str] = []
        self._gpu_lease = GpuLeaseClient(
            base_url=settings.gpu_governor_uri,
            tenant_id=settings.tenant_id,
            worker_id=settings.node_id,
            internal_token=os.getenv("MAAS_INTERNAL_TOKEN", ""),
            max_wait_ms=settings.gpu_lease_max_wait_ms,
            poll_ms=settings.gpu_lease_poll_ms,
            enabled=settings.gpu_lease_enabled,
        )
        self._gpu_model_lease: GpuLease | None = None
        self._gpu_base_lease: GpuLease | None = None
        self._telemetry = telemetry
        self._qos = qos
        self._qos_scope = QosScope(node_id=settings.node_id) if qos else None
        self._task_tenants: dict[str, int] = {}
        self._idle_unloads = 0

    async def ensure_worker_base_lease(self) -> None:
        """申请推理进程基础 CUDA context 租约。"""
        if (self._gpu_base_lease is not None or not self._settings.gpu_lease_enabled
                or not _gpu_available()):
            return
        self._gpu_base_lease = await asyncio.to_thread(
            self._gpu_lease.acquire,
            f"worker-base:inference:{self._settings.node_id}",
            self._settings.gpu_base_mb, "model-inference-worker",
            priority=20, ttl_seconds=self._settings.gpu_lease_ttl_s,
            lease_type="WORKER_BASE")
        logger.info("[INFER GPU LEASE] base acquired leaseId=%s",
                    getattr(self._gpu_base_lease, "id", "?"))

    async def release_worker_base_lease(self) -> None:
        """释放推理进程基础租约。"""
        lease = self._gpu_base_lease
        self._gpu_base_lease = None
        if lease is not None:
            await asyncio.to_thread(self._gpu_lease.release, lease, "shutdown")

    async def heartbeat_gpu_lease(self) -> None:
        """续租基础/模型租约。"""
        for lease in (self._gpu_base_lease, self._gpu_model_lease):
            if lease is not None:
                await asyncio.to_thread(
                    self._gpu_lease.heartbeat, lease, self._settings.gpu_lease_ttl_s)

    def heartbeat_gpu_lease_sync(self) -> None:
        """线程版心跳；避免 vLLM 加载阻塞 asyncio 事件循环。"""
        for lease in (self._gpu_base_lease, self._gpu_model_lease):
            if lease is not None:
                self._gpu_lease.heartbeat(lease, self._settings.gpu_lease_ttl_s)

    async def _acquire_model_lease(self, endpoint_id: str,
                                   spec: WsPayloads.ServeSpec,
                                   base_local: str | None = None,
                                   lora_local: str | None = None) -> GpuLease | None:
        """加载前申请端点模型驻留租约。"""
        if not self._settings.gpu_lease_enabled or not _gpu_available():
            return None
        required = _lease_required_mb(spec, self._settings, base_local, lora_local)
        lease = await asyncio.to_thread(
            self._gpu_lease.acquire, f"inference:{endpoint_id}", required,
            "model-inference-worker", priority=40,
            ttl_seconds=self._settings.gpu_lease_ttl_s, lease_type="RESIDENCY")
        logger.info("[INFER GPU LEASE] model acquired endpoint=%s leaseId=%s requiredMb=%s",
                    endpoint_id, getattr(lease, "id", "?"), required)
        return lease

    async def _release_model_lease(self, reason: str,
                                   observed_mb: int | None = None) -> None:
        """释放当前模型租约。"""
        lease = self._gpu_model_lease
        self._gpu_model_lease = None
        if lease is not None:
            await asyncio.to_thread(self._gpu_lease.release, lease, reason, observed_mb)
            logger.info("[INFER GPU LEASE] model released reason=%s observedMb=%s",
                        reason, observed_mb)

    def set_idle_ttl(self, seconds: float) -> None:
        """设置空闲卸载阈值（秒，0=禁用）；None 继承当前值。"""
        self._idle_ttl_s = resolve_idle_ttl(seconds, self._idle_ttl_s)

    @property
    def model_cache(self):
        """共享模型缓存实例（供 GC 使用）。"""
        return self._loader.cache

    def _record_event(self, event_type: str, reason: str, detail: dict | None = None,
                      tenant_id: int | None = None) -> None:
        """尽力上报遥测事件。"""
        if self._telemetry is not None:
            self._telemetry.record_event(event_type, reason, detail, tenant_id=tenant_id)

    def record_cache_eviction(self, reason: str, entries: int, reclaimed: int) -> None:
        """GC 淘汰后上报 cache_eviction。"""
        self._record_event("cache_eviction", f"gc_{reason}",
                           {"entries": int(entries), "reclaimedBytes": int(reclaimed)})

    def report_worker_stats(self) -> None:
        """上报 worker 计数快照。"""
        if self._telemetry is None:
            return
        cache = model_cache_metrics.snapshot()
        self._telemetry.report_stats({
            "resident_endpoints": 1 if self._service is not None else 0,
            "cache_hits": cache["hits"], "cache_misses": cache["misses"],
            "cache_evictions": cache["evictions"],
            "idle_unloads": self._idle_unloads,
            "guard_unloads": 0,
        })

    def is_loading(self) -> bool:
        """是否正在加载/切换模型（GC 应跳过）。"""
        return self._active_task is not None

    def protected_cache_paths(self) -> set[str]:
        """当前加载模型的缓存路径，GC 不得删除。"""
        service = self._service
        if service is None:
            return set()
        paths = {service.base_local}
        if service.lora_local:
            paths.add(service.lora_local)
        return paths

    async def on_assign(self, ctx: Any) -> None:
        spec = WsPayloads.ServeSpec.model_validate(ctx.spec)
        logger.info("[INFER TASK ASSIGN] taskId=%s backend=%s engine=%s base=%s lora=%s dryRun=%s",
                    ctx.task_id, spec.backend, spec.engine, spec.baseModelUri or spec.modelUri,
                    spec.loraUri or spec.adapterUri, spec.dryRun)
        if self._active_task is not None or self._running:
            await self._connector.report_ack(ctx.task_id, False, "worker busy")
            return
        self._active_task = ctx.task_id
        self._task_tenants[ctx.task_id] = int(getattr(ctx, "tenant_id", 0) or 0)
        self._cancelled.discard(ctx.task_id)
        self.set_idle_ttl(spec.idleTtlSeconds)
        await self._connector.report_ack(ctx.task_id, True)
        await self._log(ctx.task_id, "INFO", "[assign] task accepted; preparing model")
        self._start_child_log_tail(ctx.task_id)
        asyncio.create_task(self._execute(ctx, spec))
        if self._idle_ttl_s > 0:
            self._idle_task = asyncio.create_task(self._idle_watch(ctx.task_id))

    async def on_cancel(self, task_id: str, reason: str) -> None:
        self._task_tenants.pop(task_id, None)
        self._stop_cache_leases()
        self._running.discard(task_id)
        self._cancelled.add(task_id)
        self._cancel_idle_watch()
        service = self._service
        self._service = None
        self._server.state.mark_unloaded("cancelled: " + reason)
        await self._log(task_id, "WARN", f"[cancel] {reason or 'cancelled'}")
        self._stop_child_log_tail()
        if service is not None:
            logger.info("[INFER TASK CANCEL] taskId=%s reason=%s", task_id, reason)
            used_before = _gpu_used_mb()
            try:
                await asyncio.to_thread(service._backend.unload)  # noqa: SLF001 - 释放显存
            except Exception:  # noqa: BLE001 - 卸载失败仍须确认停止，避免平台卡在 STOPPING
                logger.exception("[INFER TASK CANCEL] unload failed taskId=%s", task_id)
            await self._release_model_lease("cancelled", _drop(used_before, _gpu_used_mb()))
        else:
            await self._release_model_lease("cancelled")
        await self._connector.report_result(task_id, "cancelled")
        logger.info("[INFER REPORT RESULT] taskId=%s status=cancelled", task_id)

    def _cancel_idle_watch(self) -> None:
        task = self._idle_task
        self._idle_task = None
        if task is not None and not task.done():
            task.cancel()

    async def _idle_watch(self, task_id: str) -> None:
        """空闲监视：超过阈值未活跃则卸载模型（M2-②a）。"""
        interval = max(1.0, min(self._idle_ttl_s / 2, 30.0))
        try:
            while True:
                await asyncio.sleep(interval)
                if self._service is None:
                    if task_id not in self._running:
                        return
                    continue
                if self._server.state.inflight_requests > 0:
                    continue
                if self._server.state.idle_seconds() >= self._idle_ttl_s:
                    await self._unload_idle(task_id)
                    return
        except asyncio.CancelledError:  # pragma: no cover - 取消正常退出
            return

    async def _unload_idle(self, task_id: str) -> None:
        """卸载模型并归还显存（保留端点配置，等待唤醒）；清空在途以触发 cold 上报。"""
        service = self._service
        if service is None:
            return
        if self._server.state.inflight_requests > 0:
            logger.info("[INFER IDLE UNLOAD] skipped: inflight=%s",
                        self._server.state.inflight_requests)
            return
        idle = round(self._server.state.idle_seconds(), 1)
        logger.info("[INFER IDLE UNLOAD] taskId=%s idleSeconds=%s ttl=%ss",
                    task_id, idle, self._idle_ttl_s)
        self._stop_cache_leases()
        used_before = _gpu_used_mb()
        await asyncio.to_thread(service._backend.unload)  # noqa: SLF001 - 释放显存
        await self._release_model_lease("idle_ttl", _drop(used_before, _gpu_used_mb()))
        self._service = None
        self._running.discard(task_id)
        self._idle_task = None
        self._stop_child_log_tail()
        self._server.state.mark_unloaded(f"idle_ttl: {idle}s")
        # NODE_STATUS.tasks 将为空 → scheduler 依据 lastActiveAt 判定 idle_ttl 并置 released
        self._idle_unloads += 1
        await asyncio.to_thread(
            self._record_event, "idle_unload", "idle_ttl",
            {"taskId": task_id, "idleSeconds": idle,
             "observedMb": _drop(used_before, _gpu_used_mb())},
            self._task_tenants.pop(task_id, None))
        await self._log(
            task_id, "INFO", f"[idle] 空闲 {idle}s 超过阈值 {self._idle_ttl_s}s，已卸载模型并归还显存")

    def running_tasks(self) -> list[RunningTask]:
        return [RunningTask(taskId=task_id, status="running", progress=100)
                for task_id in self._running]

    def node_status_tasks(self) -> list[WsPayloads.GpuTaskUsage]:
        """GPU 任务占用自上报（M1-④）：gpuIndex/vramUsedBytes/lastActiveAt。"""
        usages: list[WsPayloads.GpuTaskUsage] = []
        if self._service is None:
            return usages
        gpu_index = 0
        vram_used = 0
        try:
            import torch  # noqa: PLC0415

            if torch.cuda.is_available():
                gpu_index = int(torch.cuda.current_device())
                vram_used = int(torch.cuda.memory_allocated())
        except Exception:  # noqa: BLE001 - 无 torch/CPU 时忽略
            pass
        last_active = self._server.state.last_active_at
        for task_id in self._running:
            usages.append(WsPayloads.GpuTaskUsage(
                taskId=task_id, runtimeType=RuntimeType.MODEL_INFERENCE_WORKER,
                gpuIndex=gpu_index, vramUsedBytes=vram_used, lastActiveAt=last_active))
        return usages

    async def _execute(self, ctx: Any, spec: WsPayloads.ServeSpec) -> None:
        backend = None
        qos_demand = None
        self._stop_cache_leases()
        try:
            endpoint_id = spec.endpointId or ctx.task_id
            device, dry_run = self._resolve_device(spec)
            if self._qos is not None and not dry_run and device != "cpu":
                qos_demand = self._qos.begin(
                    f"inference:load:{ctx.task_id}", "model-inference-worker",
                    scope=self._qos_scope,
                    priority=self._settings.gpu_qos_priority,
                    deadline_ms=self._settings.gpu_qos_deadline_ms,
                    reason="model-load")
            await self._log(ctx.task_id, "INFO", f"[download] start model={_model_uri(spec)} dryRun={dry_run}")
            await self._connector.report_progress(ctx.task_id, "downloading", 10,
                                                  step=1, total_steps=3)
            base_local, lora_local = await self._prepare(ctx, spec, endpoint_id, dry_run)
            await self._log(ctx.task_id, "INFO",
                            f"[download] ready lora={'yes' if lora_local else 'no'}")
            backend_name = spec.backend or spec.engine or self._settings.backend
            backend = select_backend(backend_name, device, dry_run)
            request = LoadRequest(
                base_local=base_local, lora_local=lora_local,
                lora_name=spec.loraName, precision=spec.precision or self._settings.precision or None,
                device=device, max_loras=spec.maxLoras or self._settings.max_loras,
                max_lora_rank=spec.maxLoraRank or self._settings.max_lora_rank,
                gpu_memory_util=(spec.gpuMemoryUtil if spec.gpuMemoryUtil is not None
                                 else self._settings.vllm_gpu_mem_util),
                max_model_len=spec.maxModelLen)
            await self._log(ctx.task_id, "INFO",
                            f"[loading] backend={backend.name} gpuMemoryUtil={_gpu_mem_label(spec)} "
                            f"maxModelLen={spec.maxModelLen or 'default'}")
            await self._connector.report_progress(ctx.task_id, "loading", 60,
                                                  step=2, total_steps=3)
            if not dry_run and device != "cpu":
                self._gpu_model_lease = await self._acquire_model_lease(
                endpoint_id, spec, base_local, lora_local)
            load_started = time.perf_counter()
            try:
                await asyncio.to_thread(backend.load, request)
            except Exception:
                if self._metrics is not None:
                    self._metrics.observe_load(time.perf_counter() - load_started,
                                               getattr(backend, "name", "unknown"),
                                               result="failed")
                raise
            if self._metrics is not None:
                self._metrics.observe_load(time.perf_counter() - load_started,
                                           getattr(backend, "name", "unknown"), result="ok")
            if ctx.task_id in self._cancelled:
                await self._log(ctx.task_id, "WARN", "[cancel] load finished after cancel; unloading")
                await asyncio.to_thread(backend.unload)
                await self._release_model_lease("cancelled")
                return
            await self._log(ctx.task_id, "INFO", f"[loading] model loaded backend={backend.name}")
            service = InferenceService(backend, request, backend.name, device,
                                       _model_id(spec, endpoint_id))
            # 常驻服务已在监听：加载完成后置 ready，无需重新绑定端口
            self._server.state.mark_loaded(service, backend.name, device)
            self._service = service
            self._running.add(ctx.task_id)
            self._start_cache_leases(ctx.task_id, service)
            advertise_port = self._settings.advertise_port or self._server.port
            endpoint_url = f"http://{self._settings.advertise_host}:{advertise_port}/v1"
            await self._connector.report_progress(ctx.task_id, "starting", 90,
                                                  step=3, total_steps=3)
            await self._log(ctx.task_id, "INFO", f"[ready] endpoint={endpoint_url}")
            await self._connector.report_result(
                ctx.task_id, "succeeded", output_uri=endpoint_url, size_bytes=0,
                metrics={"endpointUrl": endpoint_url, "backend": backend.name,
                         "device": device, "dryRun": dry_run,
                         "loraName": spec.loraName, "adapted": lora_local is not None})
            logger.info("[INFER REPORT RESULT] taskId=%s endpointUrl=%s backend=%s",
                        ctx.task_id, endpoint_url, backend.name)
        except Exception as exc:  # noqa: BLE001 - 兜底为部署失败
            self._running.discard(ctx.task_id)
            self._task_tenants.pop(ctx.task_id, None)
            if backend is not None:
                try:
                    await asyncio.to_thread(backend.unload)
                except Exception:  # noqa: BLE001 - 清理失败不覆盖原始错误
                    logger.exception("[INFER REPORT ERROR] unload failed taskId=%s", ctx.task_id)
            detail = traceback.format_exc()
            friendly = _load_error_message(exc, spec)
            self._server.state.mark_unloaded(friendly)
            self._stop_cache_leases()
            if self._gpu_model_lease is not None:
                await self._release_model_lease("load failed")
            logger.exception("[INFER REPORT ERROR] taskId=%s", ctx.task_id)
            await self._log(ctx.task_id, "ERROR", f"[failed] {friendly}\n{detail}"[-12000:])
            await self._connector.report_error(ctx.task_id, ErrorCode.INFERENCE_LOAD_FAILED,
                                               friendly, detail)
            self._stop_child_log_tail()
        finally:
            if self._qos is not None:
                self._qos.release(qos_demand)
            if self._active_task == ctx.task_id:
                self._active_task = None
            self._cancelled.discard(ctx.task_id)

    def _start_cache_leases(self, task_id: str, service: Any) -> None:
        """为已加载端点写共享卷 lease，防止其他 worker GC 删除基模/LoRA。"""
        paths = [path for path in (service.base_local, service.lora_local)
                 if path and Path(path).is_dir()]
        if not paths:
            return
        self._lease_paths = [str(path) for path in paths]
        try:
            for path in paths:
                self._loader.cache.acquire_lease(
                    path, self._settings.node_id, task_id=task_id,
                    ttl_seconds=self._settings.model_cache_lease_ttl_s)
            self._lease_task = asyncio.create_task(self._lease_heartbeat(task_id))
        except Exception:  # noqa: BLE001 - lease 失败不阻断端点
            logger.warning("[INFER LEASE] acquire failed taskId=%s", task_id, exc_info=True)

    async def _lease_heartbeat(self, task_id: str) -> None:
        interval = max(5, self._settings.model_cache_lease_heartbeat_s)
        try:
            while self._lease_paths:
                await asyncio.sleep(interval)
                if not self._lease_paths:
                    return
                for path in list(self._lease_paths):
                    await asyncio.to_thread(
                        self._loader.cache.renew_lease, path, self._settings.node_id,
                        task_id=task_id,
                        ttl_seconds=self._settings.model_cache_lease_ttl_s)
        except asyncio.CancelledError:
            return
        except Exception:  # noqa: BLE001 - TTL 兜底
            logger.warning("[INFER LEASE] heartbeat failed taskId=%s", task_id, exc_info=True)

    def _stop_cache_leases(self) -> None:
        task = self._lease_task
        self._lease_task = None
        if task is not None and not task.done():
            task.cancel()
        for path in self._lease_paths:
            try:
                self._loader.cache.release_lease(path, self._settings.node_id)
            except Exception:  # noqa: BLE001
                logger.debug("[INFER LEASE] release failed path=%s", path)
        self._lease_paths = []

    async def _log(self, task_id: str, level: str, message: str) -> None:
        """上报生命周期日志；连接器不支持时静默跳过（便于单测注入）。"""
        reporter = getattr(self._connector, "report_log", None)
        if reporter is not None:
            await reporter(task_id, level, message)

    def _start_child_log_tail(self, task_id: str) -> None:
        """启动子进程日志 tail（entrypoint tee 文件不存在时跳过）。"""
        self._stop_child_log_tail()
        path = self._settings.log_file
        if not self._settings.capture_child_logs or not path.exists():
            return
        self._child_log_task = asyncio.create_task(
            tail_child_logs(path, self._connector, task_id,
                            self._settings.log_tail_interval_s))

    def _stop_child_log_tail(self) -> None:
        """停止子进程日志 tail。"""
        task = self._child_log_task
        self._child_log_task = None
        if task is not None and not task.done():
            task.cancel()

    def _resolve_device(self, spec: WsPayloads.ServeSpec) -> tuple[str, bool]:
        dry_run = bool(spec.dryRun) or self._settings.dry_run
        prefer = spec.device or self._settings.device
        if dry_run:
            return DEVICE_DRY_RUN, True
        backend = (spec.backend or spec.engine or self._settings.backend or "").lower()
        if backend in ("llama-cpp", "llamacpp", "llama_cpp"):
            # llama.cpp 自带 HIP/CUDA 运行时，不依赖 torch 探测。
            return ("cpu" if prefer == "cpu" else DEVICE_GPU), False
        return resolve_device(prefer), False

    async def _prepare(self, ctx: Any, spec: WsPayloads.ServeSpec, endpoint_id: str,
                       dry_run: bool) -> tuple[str, str | None]:
        base_uri = spec.baseModelUri or spec.modelUri
        lora_uri = spec.loraUri or spec.adapterUri
        if dry_run:
            return base_uri, lora_uri
        base_local = await asyncio.to_thread(
            self._loader.ensure_base_model_local, base_uri, endpoint_id)
        lora_local = None
        if lora_uri:
            lora_local = await asyncio.to_thread(
                self._loader.ensure_lora_local, lora_uri, endpoint_id)
            self._loader.validate_lora_compatible(base_local, lora_local)
        return base_local, lora_local


def _model_id(spec: WsPayloads.ServeSpec, endpoint_id: str) -> str:
    base = spec.baseModelUri or spec.modelUri or endpoint_id
    return base.rstrip("/").rsplit("/", 1)[-1] or endpoint_id



def _model_uri(spec: WsPayloads.ServeSpec) -> str:
    """模型 URI（仅用于日志，避免输出本地缓存绝对路径）。"""
    return spec.baseModelUri or spec.modelUri or "unknown"


def _gpu_mem_label(spec: WsPayloads.ServeSpec) -> str:
    """显存利用率展示值；未配置时显示 auto。"""
    value = spec.gpuMemoryUtil
    return "auto" if value is None else str(value)


def _gpu_available() -> bool:
    """是否可用 GPU。"""
    try:
        import torch  # noqa: PLC0415

        return bool(torch.cuda.is_available())
    except Exception:  # noqa: BLE001
        return False


def _gpu_used_mb() -> int | None:
    """GPU 已用显存 MiB。"""
    try:
        import torch  # noqa: PLC0415

        if not torch.cuda.is_available():
            return None
        free, total = torch.cuda.mem_get_info(0)
        return max(0, (int(total) - int(free)) // (1024 ** 2))
    except Exception:  # noqa: BLE001
        return None


def _drop(before: int | None, after: int | None) -> int | None:
    """计算释放量。"""
    return None if before is None or after is None else max(0, before - after)


def _lease_required_mb(spec: WsPayloads.ServeSpec, settings: InferenceSettings,
                       base_local: str | None = None,
                       lora_local: str | None = None) -> int:
    """按 vLLM 比例、llama.cpp 模型体积或默认值计算准入预算。"""
    util = spec.gpuMemoryUtil
    if util is None:
        util = settings.vllm_gpu_mem_util
    if util is not None:
        try:
            import torch  # noqa: PLC0415

            _free, total = torch.cuda.mem_get_info(0)
            return max(512, int((int(total) * float(util)) // (1024 ** 2)))
        except Exception:  # noqa: BLE001
            pass
    backend = (spec.backend or spec.engine or "").lower()
    if backend in ("llama-cpp", "llamacpp", "llama_cpp") and base_local:
        return estimate_model_budget_mb(base_local, lora_local,
                                        overhead_mb=2048, min_mb=2048)
    return max(512, settings.gpu_default_mb)


def _load_error_message(exc: Exception, spec: WsPayloads.ServeSpec) -> str:
    """把常见加载异常翻译为可操作的中文错误。"""
    text = str(exc)
    lower = text.lower()
    context = (f"model={_model_uri(spec)} context={spec.maxModelLen or 'default'} "
               f"gpuMemoryUtil={_gpu_mem_label(spec)}")
    if "gpu 显存不足" in lower and "请先释放" in text:
        return text
    if "no available memory for the cache blocks" in lower:
        return (f"显存预算不足，无法为 KV cache 分配显存（{context}）。"
                "请将显存利用率改为自动、降低最大上下文长度，或改用更小/量化模型。")
    if ("out of memory" in lower or "hip out of memory" in lower
            or "free memory on device" in lower or "less than desired gpu memory" in lower):
        return (f"GPU 显存不足（{context}）。请降低最大上下文长度、改用更小/量化模型，"
                "或释放同卡上的其他推理任务。")
    if "maximum context length" in lower or "max model len" in lower or "too long" in lower:
        return (f"请求或模型上下文超出限制（{context}）。请降低最大上下文长度后重试。")
    if "does not support" in lower and ("architecture" in lower or "model type" in lower):
        return (f"当前引擎不支持该模型架构（{context}）。请检查 vLLM 版本或切换推理引擎。")
    return f"模型加载失败（{context}）：{text}"
