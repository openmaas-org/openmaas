"""专用翻译 LLM worker：OpenAI 兼容、共享模型缓存、1.8B/7B 按需驻留。

文件缓存复用 inference-worker 的本地 SSD 卷；两个模型独立加载、独立空闲
卸载。显存预算以 MiB 配置，加载前查询 GPU 总量并计算 vLLM 所需比例。
"""

from __future__ import annotations

import ctypes
import gc
import json
import logging
import os
import signal
import threading
import time
import uuid
from dataclasses import dataclass, field
from datetime import datetime, timezone
from http.server import BaseHTTPRequestHandler, ThreadingHTTPServer
from pathlib import Path
from typing import Any

from maas_runtime.minio_fetcher import MinioFetcher
from maas_runtime.gpu_lease import GpuLease, GpuLeaseClient, GpuLeaseError
from maas_runtime.gpu_telemetry import GpuTelemetryClient
from maas_runtime.qos import QosClient
from maas_runtime.idle_ttl import resolve_idle_ttl
from maas_runtime.model_cache import ModelCache
from maas_runtime.model_cache_gc import ModelCacheGC
from maas_runtime import model_cache_metrics
from translation_llm_worker.backend import TranslationLlmBackend

logging.basicConfig(
    level=os.environ.get("TRANSLATION_LLM_LOG_LEVEL", "INFO").upper(),
    format="%(asctime)s %(levelname)s %(name)s:%(lineno)d %(message)s")
logger = logging.getLogger("translation_llm_worker")


def _env_int(name: str, default: int) -> int:
    """读取整数环境变量。"""
    try:
        return int(os.environ.get(name, "").strip() or default)
    except ValueError:
        return default


def _env_float(name: str, default: float) -> float:
    """读取浮点环境变量。"""
    try:
        return float(os.environ.get(name, "").strip() or default)
    except ValueError:
        return default


@dataclass(frozen=True)
class ModelSpec:
    """单个翻译模型的服务级别、缓存和显存预算。"""

    model_id: str
    aliases: tuple[str, ...]
    uri: str
    base_digest: str
    vram_budget_mib: int
    idle_ttl_s: float
    max_model_len: int
    max_new_tokens: int
    enforce_eager: bool
    tier: str


@dataclass(frozen=True)
class Settings:
    """worker 全局配置。"""

    port: int
    cache_dir: str
    max_loaded_models: int
    minio_endpoint: str
    minio_access_key: str
    minio_secret_key: str
    minio_secure: bool
    tenant_id: int
    gpu_lease_enabled: bool
    gpu_governor_uri: str
    gpu_internal_token: str
    gpu_lease_max_wait_ms: int
    gpu_lease_poll_ms: int
    gpu_lease_ttl_s: int
    gpu_lease_heartbeat_s: int
    gpu_qos_enabled: bool
    gpu_qos_uri: str
    gpu_qos_ttl_s: int
    gpu_qos_heartbeat_s: int
    telemetry_enabled: bool
    stats_interval_s: int
    cache_max_bytes: int
    cache_base_ttl_days: int
    cache_adapter_ttl_days: int
    cache_high_watermark: int
    cache_low_watermark: int
    cache_gc_interval_s: int
    cache_gc_enabled: bool
    models: tuple[ModelSpec, ...]


def load_settings() -> Settings:
    """读取环境配置；模型预算使用具体 MiB，不暴露 vLLM 比例。"""
    models = (
        ModelSpec(
            model_id="translation-hy-mt2-1.8b",
            aliases=("main", "hy-mt2-1.8b"),
            uri=os.environ.get(
                "TRANSLATION_LLM_1_8B_URI",
                "s3://maas-models/base-models/tenant-0/tencent/Hy-MT2-1.8B/main/"),
            base_digest=os.environ.get("TRANSLATION_LLM_1_8B_DIGEST", ""),
            vram_budget_mib=_env_int("TRANSLATION_LLM_1_8B_VRAM_BUDGET_MIB", 12288),
            idle_ttl_s=resolve_idle_ttl(
                _env_float("TRANSLATION_LLM_1_8B_IDLE_TTL_S", 300.0)),
            max_model_len=_env_int("TRANSLATION_LLM_1_8B_MAX_MODEL_LEN", 8192),
            max_new_tokens=_env_int("TRANSLATION_LLM_1_8B_MAX_NEW_TOKENS", 512),
            enforce_eager=os.environ.get(
                "TRANSLATION_LLM_1_8B_ENFORCE_EAGER", "true").lower()
            not in ("0", "false", "no"),
            tier="fast/standard",
        ),
        ModelSpec(
            model_id="translation-hunyuan-mt-7b",
            aliases=("hunyuan-mt-7b",),
            uri=os.environ.get(
                "TRANSLATION_LLM_7B_URI",
                "s3://maas-models/base-models/tenant-0/tencent/Hunyuan-MT-7B/main/"),
            base_digest=os.environ.get(
                "TRANSLATION_LLM_7B_DIGEST",
                "sha256:2e7c540f51bfd8190538a8009195267a9045e2119bd9f3006a6aeb47ebc11599"),
            vram_budget_mib=_env_int("TRANSLATION_LLM_7B_VRAM_BUDGET_MIB", 24576),
            idle_ttl_s=resolve_idle_ttl(
                _env_float("TRANSLATION_LLM_7B_IDLE_TTL_S", 120.0)),
            max_model_len=_env_int("TRANSLATION_LLM_7B_MAX_MODEL_LEN", 4096),
            max_new_tokens=_env_int("TRANSLATION_LLM_7B_MAX_NEW_TOKENS", 512),
            enforce_eager=os.environ.get(
                "TRANSLATION_LLM_7B_ENFORCE_EAGER", "true").lower()
            not in ("0", "false", "no"),
            tier="high",
        ),
    )
    return Settings(
        port=_env_int("TRANSLATION_LLM_WORKER_PORT", 8000),
        cache_dir=os.environ.get("TRANSLATION_LLM_CACHE_DIR", "/data/models"),
        max_loaded_models=_env_int("TRANSLATION_LLM_MAX_LOADED_MODELS", 2),
        minio_endpoint=os.environ.get("MAAS_MINIO_ENDPOINT", "localhost:9000"),
        minio_access_key=os.environ.get("MAAS_MINIO_ACCESS_KEY", ""),
        minio_secret_key=os.environ.get("MAAS_MINIO_SECRET_KEY", ""),
        minio_secure=os.environ.get("MAAS_MINIO_SECURE", "false").lower() == "true",
        tenant_id=_env_int("MAAS_TENANT_ID", 0),
        gpu_lease_enabled=os.environ.get(
            "TRANSLATION_LLM_GPU_LEASE_ENABLED", "true").lower() in ("1", "true", "yes"),
        gpu_governor_uri=os.environ.get(
            "TRANSLATION_LLM_GPU_GOVERNOR_URI", "http://maas-gateway:8080"),
        gpu_internal_token=os.environ.get("MAAS_INTERNAL_TOKEN", ""),
        gpu_lease_max_wait_ms=_env_int("TRANSLATION_LLM_GPU_LEASE_MAX_WAIT_MS", 300000),
        gpu_lease_poll_ms=_env_int("TRANSLATION_LLM_GPU_LEASE_POLL_MS", 2000),
        gpu_lease_ttl_s=_env_int("TRANSLATION_LLM_GPU_LEASE_TTL_S", 600),
        gpu_lease_heartbeat_s=_env_int("TRANSLATION_LLM_GPU_LEASE_HEARTBEAT_S", 60),
        gpu_qos_enabled=os.environ.get(
            "TRANSLATION_LLM_QOS_ENABLED", "true").lower() in ("1", "true", "yes"),
        gpu_qos_uri=os.environ.get(
            "TRANSLATION_LLM_QOS_URI",
            os.environ.get("TRANSLATION_LLM_GPU_GOVERNOR_URI", "http://maas-gateway:8080")),
        gpu_qos_ttl_s=_env_int("TRANSLATION_LLM_QOS_TTL_S", 90),
        gpu_qos_heartbeat_s=_env_int("TRANSLATION_LLM_QOS_HEARTBEAT_S", 15),
        telemetry_enabled=os.environ.get(
            "TRANSLATION_LLM_TELEMETRY_ENABLED", "true").lower() in ("1", "true", "yes"),
        stats_interval_s=_env_int("TRANSLATION_LLM_STATS_INTERVAL_S", 60),
        cache_max_bytes=_env_int("TRANSLATION_LLM_CACHE_MAX_BYTES", 200 * 1024 ** 3),
        cache_base_ttl_days=_env_int("TRANSLATION_LLM_CACHE_BASE_TTL_DAYS", 30),
        cache_adapter_ttl_days=_env_int("TRANSLATION_LLM_CACHE_ADAPTER_TTL_DAYS", 7),
        cache_high_watermark=_env_int("TRANSLATION_LLM_CACHE_HIGH_WATERMARK", 85),
        cache_low_watermark=_env_int("TRANSLATION_LLM_CACHE_LOW_WATERMARK", 75),
        cache_gc_interval_s=_env_int("TRANSLATION_LLM_CACHE_GC_INTERVAL_S", 21600),
        cache_gc_enabled=os.environ.get(
            "TRANSLATION_LLM_CACHE_GC_ENABLED", "true").lower() in ("1", "true", "yes"),
        models=models,
    )


@dataclass
class ModelSlot:
    """单个模型的可变运行状态。"""

    spec: ModelSpec
    load_lock: threading.Lock = field(default_factory=threading.Lock)
    lock: threading.Lock = field(default_factory=threading.Lock)
    backend: TranslationLlmBackend | None = None
    loading: bool = False
    inflight: int = 0
    last_active: float = field(default_factory=time.monotonic)
    error: str | None = None
    lease: Path | None = None
    gpu_lease: GpuLease | None = None
    loaded_at: str | None = None
    actual_vram_mb: int | None = None
    peak_vram_mb: int | None = None

    def snapshot(self) -> dict[str, Any]:
        """返回管理/健康接口状态。"""
        with self.lock:
            return {
                "modelId": self.spec.model_id,
                "tier": self.spec.tier,
                "modelLoaded": self.backend is not None,
                "loading": self.loading,
                "inflightRequests": self.inflight,
                "idleSeconds": round(max(0.0, time.monotonic() - self.last_active), 1),
                "idleTtlSeconds": self.spec.idle_ttl_s,
                "vramBudgetMib": self.spec.vram_budget_mib,
                "actualVramMb": self.actual_vram_mb,
                "peakVramMb": self.peak_vram_mb,
                "loadedAt": self.loaded_at,
                "gpuLeaseId": self.gpu_lease.id if self.gpu_lease else None,
                "error": self.error,
            }


class ModelManager:
    """共享缓存 + 多模型加载、LRU 驱逐、空闲卸载。"""

    def __init__(self, settings: Settings,
                 telemetry: GpuTelemetryClient | None = None) -> None:
        self._settings = settings
        self._telemetry = telemetry
        self._idle_unloads = 0
        self._gpu_lock = threading.Lock()
        self._aliases: dict[str, ModelSlot] = {}
        self._slots: list[ModelSlot] = []
        for spec in settings.models:
            slot = ModelSlot(spec)
            self._slots.append(slot)
            self._aliases[spec.model_id] = slot
            for alias in spec.aliases:
                self._aliases[alias] = slot
        fetcher = MinioFetcher(
            settings.minio_endpoint, settings.minio_access_key,
            settings.minio_secret_key, settings.minio_secure)
        self._cache = ModelCache(settings.cache_dir, fetcher, settings.tenant_id)
        self._qos = QosClient(
            base_url=settings.gpu_qos_uri,
            tenant_id=settings.tenant_id,
            worker_id="translation-llm-worker",
            internal_token=settings.gpu_internal_token,
            enabled=settings.gpu_qos_enabled,
            ttl_seconds=settings.gpu_qos_ttl_s,
            heartbeat_seconds=settings.gpu_qos_heartbeat_s,
        )
        self._gpu_lease = GpuLeaseClient(
            base_url=settings.gpu_governor_uri,
            tenant_id=settings.tenant_id,
            worker_id="translation-llm-worker",
            internal_token=settings.gpu_internal_token,
            max_wait_ms=settings.gpu_lease_max_wait_ms,
            poll_ms=settings.gpu_lease_poll_ms,
            enabled=settings.gpu_lease_enabled,
        )

    @property
    def model_cache(self) -> ModelCache:
        """共享缓存实例（供 GC 使用）。"""
        return self._cache

    def _record_event(self, event_type: str, reason: str,
                      detail: dict | None = None) -> None:
        """异步上报事件，避免卸载线程被遥测网络阻塞。"""
        if self._telemetry is None:
            return
        threading.Thread(
            target=self._telemetry.record_event,
            args=(event_type, reason, detail),
            kwargs={"tenant_id": self._settings.tenant_id},
            daemon=True, name="translation-telemetry-event").start()

    def record_cache_eviction(self, reason: str, entries: int, reclaimed: int) -> None:
        """GC 淘汰后上报 cache_eviction。"""
        self._record_event("cache_eviction", f"gc_{reason}",
                           {"entries": int(entries), "reclaimedBytes": int(reclaimed)})

    def report_worker_stats(self) -> None:
        """上报 worker 计数快照。"""
        if self._telemetry is None:
            return
        cache = model_cache_metrics.snapshot()
        loaded = sum(1 for slot in self._slots if slot.backend is not None)
        self._telemetry.report_stats({
            "resident_endpoints": loaded,
            "cache_hits": cache["hits"], "cache_misses": cache["misses"],
            "cache_evictions": cache["evictions"],
            "idle_unloads": self._idle_unloads,
            "guard_unloads": 0,
        })

    def slot(self, model: str | None) -> ModelSlot:
        """解析模型名/别名；默认使用 1.8B。"""
        name = (model or "main").strip()
        slot = self._aliases.get(name)
        if slot is None and name in ("", "auto"):
            slot = self._aliases.get("main")
        if slot is None:
            raise KeyError(f"unknown translation model: {name}")
        return slot

    def generate(self, model: str | None, messages: list[dict[str, Any]],
                 max_tokens: int, temperature: float) -> str:
        """执行一次模型生成，并在请求期间保护对应模型不被卸载。"""
        slot = self.slot(model)
        backend = self._ensure_loaded(slot)
        with slot.lock:
            slot.inflight += 1
            slot.last_active = time.monotonic()
        try:
            return backend.generate(
                messages,
                max_tokens=min(max(1, max_tokens), slot.spec.max_new_tokens),
                temperature=temperature)
        finally:
            with slot.lock:
                slot.inflight = max(0, slot.inflight - 1)
                slot.last_active = time.monotonic()

    def snapshots(self) -> list[dict[str, Any]]:
        """返回所有模型状态。"""
        return [slot.snapshot() for slot in self._slots]

    def unload(self, model: str, reason: str) -> bool:
        """卸载指定模型；有在途请求/加载时拒绝。"""
        slot = self.slot(model)
        return self._unload_slot(slot, reason)

    def unload_all(self, reason: str) -> list[dict[str, Any]]:
        """逐个卸载空闲模型，返回每个模型结果。"""
        result = []
        for slot in self._slots:
            result.append({"modelId": slot.spec.model_id,
                           "unloaded": self._unload_slot(slot, reason)})
        return result

    def maybe_unload_idle(self) -> None:
        """按模型各自的 idle TTL 回收。"""
        for slot in self._slots:
            if slot.spec.idle_ttl_s <= 0:
                continue
            with slot.lock:
                if (slot.backend is None or slot.loading or slot.inflight > 0
                        or time.monotonic() - slot.last_active < slot.spec.idle_ttl_s):
                    continue
            self._unload_slot(slot, "idle_ttl")

    def _ensure_loaded(self, slot: ModelSlot) -> TranslationLlmBackend:
        """加载模型；必要时按 LRU 驱逐空闲模型，并查询真实 GPU 总量。"""
        with slot.load_lock:
            with slot.lock:
                if slot.backend is not None:
                    return slot.backend
                slot.loading = True
                slot.error = None
            gpu_lease: GpuLease | None = None
            cache_lease: Path | None = None
            try:
                with self._gpu_lock:
                    self._make_room(slot)
                    gpu_lease = self._gpu_lease.acquire(
                        f"translation:{slot.spec.model_id}",
                        slot.spec.vram_budget_mib,
                        "translation-llm-worker",
                        priority=30,
                        ttl_seconds=self._settings.gpu_lease_ttl_s,
                        lease_type="RESIDENCY",
                    )
                    total_bytes, free_bytes, util = self._gpu_budget(slot.spec)
                    if free_bytes < int(util * total_bytes):
                        raise RuntimeError(
                            f"GPU 显存不足：需要 {slot.spec.vram_budget_mib} MiB，"
                            f"当前空闲 {free_bytes // 1024**2} MiB")
                    path = self._cache.ensure(
                        slot.spec.uri, "base",
                        base_digest=slot.spec.base_digest)
                    cache_lease = self._cache.acquire_lease(
                        path, owner="translation-llm-worker",
                        ttl_seconds=max(86400, int(slot.spec.idle_ttl_s * 4)))
                    used_before = _gpu_used_mb()
                    try:
                        backend = TranslationLlmBackend()
                        backend.load(
                            str(path),
                            gpu_memory_utilization=util,
                            max_model_len=slot.spec.max_model_len,
                            enforce_eager=slot.spec.enforce_eager,
                        )
                        used_after = _gpu_used_mb()
                        measured_mb = None
                        if used_before is not None and used_after is not None:
                            measured_mb = max(0, used_after - used_before)
                    except Exception:
                        try:
                            self._cache.release_lease(
                                cache_lease, owner="translation-llm-worker")
                        except Exception:  # noqa: BLE001
                            logger.debug("release failed-load lease error", exc_info=True)
                        if gpu_lease is not None:
                            self._gpu_lease.release(gpu_lease, "load failed")
                        raise
                with slot.lock:
                    slot.backend = backend
                    slot.lease = cache_lease
                    slot.gpu_lease = gpu_lease
                    slot.loaded_at = datetime.now(timezone.utc).isoformat()
                    slot.actual_vram_mb = measured_mb
                    slot.peak_vram_mb = measured_mb
                    slot.last_active = time.monotonic()
                logger.info(
                    "event=translation_llm.load model=%s tier=%s totalMiB=%s "
                    "budgetMiB=%s actualMiB=%s util=%.4f cache=%s",
                    slot.spec.model_id, slot.spec.tier,
                    total_bytes // 1024**2, slot.spec.vram_budget_mib,
                    measured_mb, util, path)
                self._report_task_context(slot, "residency", finished=False)
                return backend
            except Exception as exc:  # noqa: BLE001 - 由 HTTP 层转 503
                if gpu_lease is not None:
                    self._gpu_lease.release(gpu_lease, "load failed")
                with slot.lock:
                    slot.backend = None
                    slot.gpu_lease = None
                    slot.error = str(exc)
                logger.exception("event=translation_llm.load status=error model=%s",
                                 slot.spec.model_id)
                raise
            finally:
                with slot.lock:
                    slot.loading = False

    def _gpu_budget(self, spec: ModelSpec) -> tuple[int, int, float]:
        """查询 GPU 总量/空闲量，把 MiB 预算换算为 vLLM 比例。"""
        import torch  # noqa: PLC0415

        if not torch.cuda.is_available():
            raise RuntimeError("GPU unavailable for translation-llm-worker")
        free_bytes, total_bytes = torch.cuda.mem_get_info(0)
        budget_bytes = spec.vram_budget_mib * 1024**2
        if budget_bytes > total_bytes:
            raise RuntimeError(
                f"vramBudgetMib={spec.vram_budget_mib} 超过 GPU 总量 "
                f"{total_bytes // 1024**2} MiB")
        util = max(0.05, min(0.95, budget_bytes / total_bytes))
        return total_bytes, free_bytes, util

    def _make_room(self, incoming: ModelSlot) -> None:
        """按最大加载数和显存预算腾出空间；只驱逐空闲模型。"""
        while True:
            loaded = [slot for slot in self._slots if slot.backend is not None]
            free_bytes, _ = self._gpu_free()
            budget = incoming.spec.vram_budget_mib * 1024**2
            if len(loaded) < self._settings.max_loaded_models and free_bytes >= budget:
                return
            candidates = [slot for slot in loaded
                          if slot is not incoming and slot.inflight == 0
                          and not slot.loading]
            if not candidates:
                return
            candidates.sort(key=lambda item: item.last_active)
            self._unload_slot(candidates[0], "lru_evict")

    @staticmethod
    def _gpu_free() -> tuple[int, int]:
        """返回 GPU 空闲/总量字节；无 GPU 时返回 0。"""
        try:
            import torch  # noqa: PLC0415

            if torch.cuda.is_available():
                return torch.cuda.mem_get_info(0)
        except Exception:  # noqa: BLE001
            pass
        return 0, 0

    def _unload_slot(self, slot: ModelSlot, reason: str) -> bool:
        """卸载单个模型，释放缓存 lease 和 host/GPU 资源。"""
        with slot.load_lock:
            with slot.lock:
                if slot.backend is None or slot.loading or slot.inflight > 0:
                    return False
                backend = slot.backend
                lease = slot.lease
                gpu_lease = slot.gpu_lease
                slot.backend = None
                slot.lease = None
                slot.gpu_lease = None
            used_before = _gpu_used_mb()
            try:
                backend.unload()
            finally:
                if lease is not None:
                    try:
                        self._cache.release_lease(
                            lease, owner="translation-llm-worker")
                    except Exception:  # noqa: BLE001
                        logger.debug("release lease failed", exc_info=True)
                _release_host_memory()
                used_after = _gpu_used_mb()
                observed_mb = None
                if used_before is not None and used_after is not None:
                    observed_mb = max(0, used_before - used_after)
                self._report_task_context(slot, "finished", finished=True)
                if gpu_lease is not None:
                    self._gpu_lease.release(gpu_lease, reason, observed_mb)
                with slot.lock:
                    slot.loaded_at = None
                    slot.actual_vram_mb = None
                    slot.peak_vram_mb = None
                logger.info("event=translation_llm.unload model=%s reason=%s releasedMiB=%s",
                            slot.spec.model_id, reason, observed_mb)
                if reason == "idle_ttl":
                    self._idle_unloads += 1
                    self._record_event("idle_unload", "idle_ttl", {
                        "modelId": slot.spec.model_id,
                        "observedMb": observed_mb,
                    })
            return True

    def _report_task_context(self, slot: ModelSlot, phase: str, *,
                             finished: bool = False) -> None:
        """上报翻译模型驻留上下文与实测显存。"""
        with slot.lock:
            lease = slot.gpu_lease
            actual = slot.actual_vram_mb
            peak = slot.peak_vram_mb
            started = slot.loaded_at
        if lease is None:
            return
        try:
            self._gpu_lease.report_task_context({
                "taskId": f"translation:{slot.spec.model_id}",
                "runtimeType": "translation-llm-worker",
                "workerId": "translation-llm-worker",
                "kind": "translation",
                "title": "翻译模型驻留",
                "subtitle": slot.spec.model_id,
                "phase": phase,
                "progress": None,
                "actualVramMb": actual,
                "peakVramMb": peak,
                "startedAt": started,
                "finishedAt": datetime.now(timezone.utc).isoformat() if finished else None,
                "refUrl": "/translation",
                "metadata": {
                    "模型": slot.spec.model_id,
                    "tier": slot.spec.tier,
                    "预算MiB": str(slot.spec.vram_budget_mib),
                },
            })
        except Exception as exc:  # noqa: BLE001 - 上下文失败不影响租约
            logger.warning("event=translation_llm.task_context status=error model=%s err=%s",
                           slot.spec.model_id, exc)

    def report_task_contexts(self) -> None:
        """周期刷新所有已加载模型的资源上下文。"""
        for slot in self._slots:
            with slot.lock:
                loaded = slot.backend is not None
            if loaded:
                self._report_task_context(slot, "residency", finished=False)

    def hold_interactive(self, task_id: str):
        """持有交互 demand，供 imagegen 在 step 边界让出。"""
        return self._qos.hold_interactive(task_id, "translation-llm-worker")

    def heartbeat_gpu_leases(self) -> None:
        """为已加载模型续租；失败仅告警，TTL reaper 兜底。"""
        for slot in self._slots:
            with slot.lock:
                lease = slot.gpu_lease
            if lease is None:
                continue
            try:
                self._gpu_lease.heartbeat(
                    lease, self._settings.gpu_lease_ttl_s)
            except Exception as exc:  # noqa: BLE001
                logger.warning("event=translation_llm.gpu_lease heartbeat model=%s err=%s",
                               slot.spec.model_id, exc)


def _gpu_used_mb() -> int | None:
    """返回 GPU 已用显存 MiB；不可用时返回 None。"""
    free_bytes, total_bytes = ModelManager._gpu_free()
    if total_bytes <= 0:
        return None
    return max(0, (int(total_bytes) - int(free_bytes)) // (1024 ** 2))


def _release_host_memory() -> None:
    """回收 Python 循环引用和 glibc 空闲 arena。"""
    gc.collect()
    try:
        ctypes.CDLL("libc.so.6").malloc_trim(0)
    except Exception:  # noqa: BLE001
        pass


def _now() -> int:
    """OpenAI 响应时间戳。"""
    return int(datetime.now(timezone.utc).timestamp())


def _json_bytes(payload: dict[str, Any]) -> bytes:
    """序列化 JSON。"""
    return json.dumps(payload, ensure_ascii=False).encode("utf-8")


def _handler(manager: ModelManager, settings: Settings):
    """构建 HTTP handler。"""
    class Handler(BaseHTTPRequestHandler):
        def log_message(self, *args: Any) -> None:  # noqa: ANN002
            """关闭默认访问日志。"""

        def do_GET(self) -> None:  # noqa: N802
            path = self.path.split("?", 1)[0]
            if path in ("/healthz/live", "/healthz/startup"):
                self._json(200, {"status": "ok"})
            elif path in ("/healthz/ready", "/healthz"):
                self._json(200, {"status": "ready", "models": manager.snapshots()})
            elif path == "/admin/state":
                self._json(200, {"models": manager.snapshots()})
            elif path == "/v1/models":
                self._json(200, {"object": "list", "data": [
                    {"id": item.spec.model_id, "object": "model",
                     "created": _now(), "owned_by": "maas"}
                    for item in manager._slots  # noqa: SLF001 - 只读列表
                ]})
            else:
                self._json(404, {"error": "not found"})

        def do_POST(self) -> None:  # noqa: N802
            path = self.path.split("?", 1)[0]
            payload = self._read_json()
            if payload is None:
                self._json(400, {"error": "invalid json"})
                return
            if path == "/admin/unload":
                model = str(payload.get("model") or "all")
                reason = str(payload.get("reason") or "manual")
                if model == "all":
                    self._json(200, {"results": manager.unload_all(reason)})
                else:
                    try:
                        ok = manager.unload(model, reason)
                    except KeyError as exc:
                        self._json(404, {"error": str(exc)})
                        return
                    self._json(200 if ok else 409, {
                        "model": model, "unloaded": ok,
                        "models": manager.snapshots()})
                return
            if path != "/v1/chat/completions":
                self._json(404, {"error": "not found"})
                return
            if payload.get("stream"):
                self._json(400, {"error": "stream is not supported"})
                return
            try:
                messages = payload.get("messages") or [
                    {"role": "user", "content": payload.get("prompt", "")}]
                with manager.hold_interactive(f"translation:{uuid.uuid4().hex}"):
                    text = manager.generate(
                        payload.get("model"),
                        messages,
                        max_tokens=int(payload.get("max_tokens", 256)),
                        temperature=float(payload.get("temperature", 0.2)))
            except KeyError as exc:
                self._json(400, {"error": str(exc)})
                return
            except GpuLeaseError as exc:
                logger.warning("event=translation_llm.request status=lease_error code=%s err=%s",
                               exc.code, exc)
                self._json(503, {"error": str(exc), "code": exc.code})
                return
            except Exception as exc:  # noqa: BLE001 - 模型未就绪/推理失败
                logger.exception("event=translation_llm.request status=error")
                self._json(503, {"error": str(exc)})
                return
            slot = manager.slot(str(payload.get("model") or "main"))
            self._json(200, {
                "id": "chatcmpl-translation-llm",
                "object": "chat.completion",
                "created": _now(),
                "model": slot.spec.model_id,
                "choices": [{
                    "index": 0,
                    "message": {"role": "assistant", "content": text},
                    "finish_reason": "stop",
                }],
                "usage": {"prompt_tokens": 0, "completion_tokens": 0,
                          "total_tokens": 0},
            })

        def _read_json(self) -> dict[str, Any] | None:
            try:
                length = int(self.headers.get("Content-Length", "0"))
                return json.loads(self.rfile.read(length) or b"{}")
            except (ValueError, OSError):
                return None

        def _json(self, status: int, payload: dict[str, Any]) -> None:
            body = _json_bytes(payload)
            self.send_response(status)
            self.send_header("Content-Type", "application/json")
            self.send_header("Content-Length", str(len(body)))
            self.end_headers()
            self.wfile.write(body)

    return Handler


def _gpu_lease_loop(manager: ModelManager, stop: threading.Event,
                    interval_s: float) -> None:
    """后台续租常驻模型。"""
    while not stop.wait(max(5.0, interval_s)):
        try:
            manager.heartbeat_gpu_leases()
            manager.report_task_contexts()
        except Exception:  # noqa: BLE001
            logger.exception("event=translation_llm.gpu_lease status=error")


def _idle_loop(manager: ModelManager, stop: threading.Event) -> None:
    """后台按模型 TTL 回收。"""
    while not stop.wait(5.0):
        try:
            manager.maybe_unload_idle()
        except Exception:  # noqa: BLE001
            logger.exception("event=translation_llm.idle status=error")


def _telemetry_loop(manager: ModelManager, stop: threading.Event,
                    interval_s: int) -> None:
    """周期上报缓存/卸载快照。"""
    while not stop.wait(max(15.0, float(interval_s))):
        try:
            manager.report_worker_stats()
        except Exception:  # noqa: BLE001 - 遥测失败不影响服务
            logger.warning("event=translation_llm.telemetry status=error", exc_info=True)


def _cache_gc_loop(gc: ModelCacheGC, stop: threading.Event, interval_s: int) -> None:
    """启动后延迟 5 分钟执行，之后按配置周期 GC。"""
    if stop.wait(300.0):
        return
    while not stop.is_set():
        try:
            gc.run_once()
        except Exception:  # noqa: BLE001 - GC 失败不影响翻译
            logger.exception("event=translation_llm.cache_gc status=error")
        if stop.wait(max(300.0, float(interval_s))):
            return


def main() -> None:
    """启动专用翻译 LLM worker。"""
    settings = load_settings()
    telemetry = (GpuTelemetryClient(
        settings.gpu_governor_uri, settings.tenant_id, "translation-llm-worker",
        "translation-llm-worker", settings.gpu_internal_token)
        if settings.telemetry_enabled else None)
    manager = ModelManager(settings, telemetry=telemetry)
    stop = threading.Event()
    signal.signal(signal.SIGTERM, lambda *_: (_ for _ in ()).throw(KeyboardInterrupt()))
    threading.Thread(target=_idle_loop, args=(manager, stop), daemon=True,
                     name="translation-llm-idle").start()
    threading.Thread(target=_gpu_lease_loop,
                     args=(manager, stop, settings.gpu_lease_heartbeat_s),
                     daemon=True, name="translation-llm-gpu-lease").start()
    if telemetry is not None:
        threading.Thread(target=_telemetry_loop,
                         args=(manager, stop, settings.stats_interval_s),
                         daemon=True, name="translation-llm-telemetry").start()
    if settings.cache_gc_enabled:
        gc = ModelCacheGC(
            manager.model_cache,
            max_bytes=settings.cache_max_bytes,
            base_ttl_days=settings.cache_base_ttl_days,
            adapter_ttl_days=settings.cache_adapter_ttl_days,
            high_watermark=settings.cache_high_watermark,
            low_watermark=settings.cache_low_watermark,
            is_busy=lambda: any(slot.loading for slot in manager._slots),  # noqa: SLF001
            on_evict=manager.record_cache_eviction,
        )
        threading.Thread(target=_cache_gc_loop,
                         args=(gc, stop, settings.cache_gc_interval_s),
                         daemon=True, name="translation-llm-cache-gc").start()
    server = ThreadingHTTPServer(("0.0.0.0", settings.port),
                                 _handler(manager, settings))
    logger.info(
        "event=translation_llm.start models=%s cache=%s maxLoaded=%s port=%s",
        [item.model_id for item in settings.models], settings.cache_dir,
        settings.max_loaded_models, settings.port)
    try:
        server.serve_forever()
    except KeyboardInterrupt:
        pass
    finally:
        stop.set()
        manager.unload_all("shutdown")
        server.server_close()


if __name__ == "__main__":
    main()
