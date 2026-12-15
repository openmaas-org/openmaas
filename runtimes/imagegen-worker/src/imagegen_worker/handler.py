# AI-MaaS - AI Model as a Service Platform
# Copyright (c) 2026 清如许 <solomonxu@163.com>
# SPDX-License-Identifier: Apache-2.0

"""ImageGenWorker TASK_ASSIGN 处理：本地化 base/LoRA → 加载 → 单任务生成。

Step 4：
- 校验 ImageGenTaskSpec；
- 使用共享缓存按 digest 复用 base/LoRA；
- 单任务串行、ACK/进度/结果/错误/取消；
- 水印后处理、MinIO 出图并回传 outputUri。
"""

from __future__ import annotations

import asyncio
import hashlib
import logging
import math
import os
import tempfile
import time
import traceback
from datetime import datetime, timezone
from pathlib import Path
from typing import Any

from PIL import Image
from maas_runtime.minio_fetcher import MinioFetcher
from maas_runtime.model_cache import ModelCache
from maas_runtime.gpu_lease import GpuLease, GpuLeaseClient, GpuLeaseError
from maas_runtime.qos import QosClient, YieldGate
from maas_runtime.gpu_telemetry import GpuTelemetryClient
from maas_runtime.idle_ttl import resolve_idle_ttl
from maas_runtime.model_budget import estimate_budget_from_size_bytes, path_size_bytes
from maas_runtime import model_cache_metrics
from maas_runtime.protocol import (
    ErrorCode,
    RunningTask,
    RuntimeCapabilities,
    RuntimeType,
    WsPayloads,
)
from imagegen_worker.engine import (
    EngineHostOOM,
    EngineOOM,
    EngineUnavailable,
    GenerationHooks,
    GenerationRequest,
    ImageEngine,
    engine_capabilities,
    pipeline_class,
)
from imagegen_worker.nsfw import NsfwClassifier
from imagegen_worker.output import OutputError, OutputWriter
from imagegen_worker.postprocess import (
    NsfwBlocked,
    PostprocessError,
    classify_image,
    postprocess,
    watermark_image,
)
from imagegen_worker.settings import ImageGenSettings

logger = logging.getLogger(__name__)


#: 单文件 SDXL 从同前缀补齐的 diffusers 配置（不下载大权重）。
_SINGLE_FILE_CONFIGS = [
    "model_index.json",
    "scheduler/scheduler_config.json",
    "tokenizer/merges.txt", "tokenizer/special_tokens_map.json",
    "tokenizer/tokenizer_config.json", "tokenizer/vocab.json",
    "tokenizer_2/merges.txt", "tokenizer_2/special_tokens_map.json",
    "tokenizer_2/tokenizer_config.json", "tokenizer_2/vocab.json",
    "text_encoder/config.json", "text_encoder_2/config.json",
    "unet/config.json", "vae/config.json",
]


def _path_bytes(path: str | Path) -> int:
    """兼容导出：本地模型目录/文件占用。"""
    return path_size_bytes(path)


def _clear_oom_frames(ex: BaseException) -> None:
    """清空 OOM traceback 中引擎/框架帧的局部变量。

    Python 异常 traceback 会保留每一帧的局部变量；其中 pipe、text_encoder、
    prompt_embeds 等大张量会让后续 unload 无法真正归还显存。保留当前
    handler 帧，清空更深层的引擎/库帧。
    """
    seen: set[int] = set()
    current: BaseException | None = ex
    while current is not None and id(current) not in seen:
        seen.add(id(current))
        tb = current.__traceback__
        while tb is not None:
            if tb.tb_frame.f_code.co_filename != __file__:
                traceback.clear_frames(tb)
            tb = tb.tb_next
        current = current.__cause__ or current.__context__


def _prompt_tokens(base_local: str | Path, text: str | None) -> int | None:
    """用模型自带 tokenizer 统计 prompt token；失败返回 None。"""
    if not text:
        return 0
    try:
        from transformers import AutoTokenizer  # noqa: PLC0415

        tokenizer = AutoTokenizer.from_pretrained(
            str(Path(base_local) / "processor"), local_files_only=True)
        return len(tokenizer(text).input_ids)
    except Exception:  # noqa: BLE001 - tokenizer 不可用时由上层记录并跳过
        logger.warning("[IMAGEGEN PROMPT] tokenizer unavailable base=%s", base_local,
                       exc_info=True)
        return None


def _is_gpu_oom(ex: BaseException) -> bool:
    """识别 GPU/HIP OOM，包含被包装的底层异常。"""
    seen: set[int] = set()
    current: BaseException | None = ex
    while current is not None and id(current) not in seen:
        seen.add(id(current))
        if isinstance(current, EngineHostOOM):
            return False
        if isinstance(current, EngineOOM):
            return True
        name = type(current).__name__.lower()
        text = str(current).lower()
        if name in ("outofmemoryerror", "engineoom"):
            return True
        if "hip out of memory" in text or "cuda out of memory" in text:
            return True
        current = current.__cause__ or current.__context__
    return False


def _gpu_mem_info() -> tuple[int, int] | None:
    """返回 (free, total) 字节；无 GPU/依赖时返回 None。"""
    try:
        import torch  # noqa: PLC0415

        if not torch.cuda.is_available():
            return None
        return torch.cuda.mem_get_info()
    except Exception:  # noqa: BLE001 - 预检不可用不阻断 CPU/dry-run
        return None


def _iso_time(ts: float | None) -> str | None:
    """epoch 秒转 UTC ISO；空值返回 None。"""
    if ts is None:
        return None
    return datetime.fromtimestamp(ts, timezone.utc).isoformat()


def _gpu_used_mb() -> int | None:
    """返回 GPU 已用显存 MiB；不可用时返回 None。"""
    info = _gpu_mem_info()
    if info is None:
        return None
    free, total = info
    return max(0, (int(total) - int(free)) // (1024 ** 2))




def _torch_mem_mb() -> tuple[int | None, int | None]:
    """返回当前/峰值 PyTorch 显存 MiB；CPU 或依赖不可用返回 (None, None)。"""
    try:
        import torch  # noqa: PLC0415

        if not torch.cuda.is_available():
            return None, None
        return (int(torch.cuda.memory_allocated()) // (1024 ** 2),
                int(torch.cuda.max_memory_allocated()) // (1024 ** 2))
    except Exception:  # noqa: BLE001 - 显存统计失败不影响生成
        return None, None


def _read_meminfo() -> dict[str, int]:
    """读取 /proc/meminfo 的字节字段；不可用时返回空。"""
    values: dict[str, int] = {}
    try:
        for line in Path("/proc/meminfo").read_text(encoding="utf-8").splitlines():
            parts = line.split()
            if len(parts) >= 2 and parts[0].endswith(":"):
                values[parts[0][:-1]] = int(parts[1]) * 1024
    except (OSError, ValueError):
        return {}
    return values


def _read_cgroup_memory() -> tuple[int, int | None, int] | None:
    """返回 (currentBytes, maxBytes, reclaimableFileBytes)；max 为 None。

    cgroup v2 的 ``memory.current`` 包含 page cache。模型权重读入后，
    ``active_file`` 和 ``inactive_file`` 都可能很大；它们都属于可回收文件
    缓存，不能只扣 ``inactive_file``。真正不可回收的是匿名内存、内核内存
    以及 dirty/writeback/shmem 文件页。
    """
    try:
        current = int(Path("/sys/fs/cgroup/memory.current").read_text().strip())
        raw_max = Path("/sys/fs/cgroup/memory.max").read_text().strip()
        maximum = None if raw_max == "max" else int(raw_max)
        file_cache = 0
        shmem = 0
        file_dirty = 0
        file_writeback = 0
        try:
            for line in Path("/sys/fs/cgroup/memory.stat").read_text(
                    encoding="utf-8").splitlines():
                parts = line.split()
                if len(parts) != 2:
                    continue
                if parts[0] == "file":
                    file_cache = int(parts[1])
                elif parts[0] == "shmem":
                    shmem = int(parts[1])
                elif parts[0] == "file_dirty":
                    file_dirty = int(parts[1])
                elif parts[0] == "file_writeback":
                    file_writeback = int(parts[1])
        except (OSError, ValueError):
            file_cache = 0
        reclaimable_file = max(0, file_cache - shmem - file_dirty - file_writeback)
        return current, maximum, reclaimable_file
    except (OSError, ValueError):
        return None


def _ensure_host_capacity(base_local: str | Path, settings: Any,
                          required_bytes: int | None = None) -> None:
    """加载前检查主机与 cgroup 可用内存，避免大模型拖死整机。

    可用量取主机 ``MemAvailable`` 与 cgroup 有效余量的较小值。cgroup
    ``memory.current`` 中的文件缓存（active + inactive）在内存压力下可回收，
    计算工作集时扣除，避免把模型文件缓存误判成不可用内存。
    """
    if not getattr(settings, "imagegen_memory_guard_enabled", True):
        return
    model_bytes = _path_bytes(base_local)
    if model_bytes <= 0 and required_bytes is None:
        return
    estimate = required_bytes if required_bytes is not None else int(
        model_bytes * float(settings.imagegen_host_memory_factor))
    host_reserve = int(settings.imagegen_host_memory_reserve_mb) * 1024 ** 2
    cgroup_reserve = int(settings.imagegen_cgroup_memory_reserve_mb) * 1024 ** 2
    reserve = max(host_reserve, cgroup_reserve)
    required = estimate + reserve
    gib = 1024 ** 3

    info = _read_meminfo()
    host_available = info.get("MemAvailable")
    cgroup = _read_cgroup_memory()
    cgroup_available = None
    cgroup_detail = "不可用"
    if cgroup is not None:
        current, maximum, reclaimable_file = cgroup
        if maximum is not None:
            working = max(0, current - max(0, reclaimable_file))
            cgroup_available = max(0, maximum - working)
            cgroup_detail = (
                f"限额 {maximum / gib:.1f} GiB，工作集 {working / gib:.1f} GiB，"
                f"可回收缓存 {reclaimable_file / gib:.1f} GiB，有效余量 "
                f"{cgroup_available / gib:.1f} GiB")

    host_short = host_available is not None and host_available < required
    cgroup_short = cgroup_available is not None and cgroup_available < required
    if not host_short and not cgroup_short:
        return

    details: list[str] = []
    if host_short:
        details.append(f"主机可用 {host_available / gib:.1f} GiB")
    if cgroup_short:
        details.append(f"容器余量不足（{cgroup_detail}）")
    if host_available is None and not cgroup_short:
        details.append("主机 MemAvailable 不可用")
    if host_short and cgroup_short:
        severity = "主机和容器内存均不足"
    elif cgroup_short:
        severity = "容器内存余量不足"
    else:
        severity = "主机内存不足"
    message = (
        f"图像模型未加载：系统内存不足（{severity}）。预计峰值 {estimate / gib:.1f} GiB，"
        f"安全余量 {reserve / gib:.1f} GiB，最低需要 {required / gib:.1f} GiB；"
        + "；".join(details)
        + "。请释放已驻留模型、等待其他任务结束，或改用更小的模型/分辨率。"
    )
    logger.warning("[IMAGEGEN MEMORY GUARD] base=%s required=%.2fGiB host=%.2fGiB "
                   "cgroup=%s short_host=%s short_cgroup=%s",
                   base_local, required / gib,
                   (host_available or 0) / gib, cgroup_detail, host_short, cgroup_short)
    raise EngineHostOOM(message)


def _ensure_gpu_capacity(base_local: str | Path, device_pref: str,
                         required_bytes: int | None = None,
                         headroom_bytes: int = 0) -> None:
    """加载前检查显存；被推理端点占用时明确拒绝，避免长时间加载后 OOM。"""
    pref = str(device_pref or "auto").strip().lower()
    if pref in ("cpu", "dry-run"):
        return
    info = _gpu_mem_info()
    if info is None:
        return
    free_bytes, _total_bytes = info
    required = required_bytes if required_bytes is not None else (
        estimate_budget_from_size_bytes(_path_bytes(base_local), overhead_mb=2048,
                                        min_mb=2048, default_mb=2048) * 1024 ** 2)
    required += max(0, int(headroom_bytes))
    if free_bytes >= required:
        return
    gib = 1024 ** 3
    raise EngineOOM(
        f"GPU 显存不足：模型约需 {required / gib:.1f} GiB，当前仅空闲 "
        f"{free_bytes / gib:.1f} GiB。可能被推理端点占用，请先停止推理端点，"
        "或等待其空闲卸载后重试。")


def _adapter_display_name(path: str | Path | None, source_uri: str | None = None) -> str:
    """优先使用原始 URI 判断 adapter 类型；缓存目录名会丢失文件名。"""
    return (source_uri or str(path or "")).lower()


def _is_quantized_adapter(path: str | Path | None,
                          source_uri: str | None = None) -> bool:
    """识别 Viggle fp8/int8 单文件 transformer（非 LoRA）。"""
    name = _adapter_display_name(path, source_uri)
    return "fp8_e4m3fn" in name or "int8_convrot" in name


def _is_gguf_adapter(path: str | Path | None, source_uri: str | None = None) -> bool:
    """GGUF 当前没有 diffusers loader，明确拒绝。"""
    return _adapter_display_name(path, source_uri).endswith(".gguf")


class PromptTooLong(RuntimeError):
    """提示词超过 token 上限，拒绝进入显存加载/生成阶段。"""


class AssetLocalizer:
    """把平台下发的 s3 URI 本地化到共享缓存。"""

    def __init__(self, settings: ImageGenSettings) -> None:
        self._fetcher = MinioFetcher(settings.minio_endpoint, settings.minio_access_key,
                                     settings.minio_secret_key, settings.minio_secure)
        self.cache = ModelCache(settings.models_cache, self._fetcher, settings.tenant_id)

    def base(self, uri: str, digest: str) -> Path:
        """按 base digest 复用基模；单文件变体补同前缀的 diffusers 配置。"""
        local = self.cache.ensure(uri, "base", base_digest=digest)
        if uri.lower().endswith(".safetensors"):
            config_uri = uri.rsplit("/", 1)[0] + "/"
            missing = [name for name in _SINGLE_FILE_CONFIGS
                       if not (local / name).is_file()]
            if missing:
                try:
                    self._fetcher.download_files(config_uri, missing, local)
                except Exception:  # noqa: BLE001 - 配置不可用时由引擎明确失败
                    logger.warning("[IMAGEGEN CACHE] config fetch failed uri=%s",
                                   config_uri, exc_info=True)
        if uri.lower().endswith(".safetensors"):
            (local / ".entry").write_text(Path(uri).name, encoding="utf-8")
        return local

    def adapter(self, uri: str, base_digest: str, adapter_digest: str) -> Path:
        """按 base+adapter digest 复用 LoRA。"""
        return self.cache.ensure(uri, "lora", base_digest=base_digest,
                                 adapter_digest=adapter_digest)

    def condition(self, uri: str, digest: str | None) -> Path:
        """本地化一张生成条件图，返回图片文件路径。"""
        local = self.cache.ensure(uri, "condition", base_digest=digest)
        files = [p for p in local.rglob("*")
                 if p.is_file() and p.name != "_cache-meta.json"
                 and p.suffix.lower() in (".png", ".jpg", ".jpeg", ".webp")]
        if not files:
            raise EngineUnavailable("condition image not found")
        return files[0]

    def components(self, uri: str, digest: str) -> Path:
        """只缓存 Qwen 解码/编码所需组件，不下载父模型 transformer。"""
        root_uri = uri.rstrip("/") + "/"
        names = ("model_index.json", "scheduler/", "processor/",
                 "text_encoder/", "vae/", "transformer/config.json")
        cached: dict[str, Path] = {}
        for name in names:
            cached[name] = self.cache.ensure(root_uri + name, "component",
                                             base_digest=digest)
        # 构造一个只含组件的最小 diffusers 根目录；transformer 由量化文件提供。
        root = Path(tempfile.mkdtemp(prefix="maas-qwen-components-"))
        for name, path in cached.items():
            target = root / name.rstrip("/")
            if name.endswith("/"):
                target.symlink_to(path, target_is_directory=True)
            else:
                target.parent.mkdir(parents=True, exist_ok=True)
                target.symlink_to(path / Path(name).name)
        return root


class ImageGenTaskHandler:
    """单 worker 单任务串行的图像生成处理器。"""

    def __init__(self, connector: Any, settings: ImageGenSettings, engine: ImageEngine,
                 localizer: AssetLocalizer | None = None,
                 output_writer: OutputWriter | None = None,
                 nsfw_classifier: NsfwClassifier | None = None,
                 metrics: Any = None, gpu_lease_client: Any = None,
                 telemetry: GpuTelemetryClient | None = None) -> None:
        self._connector = connector
        self._settings = settings
        self._engine = engine
        self._metrics = metrics
        self._localizer = localizer or AssetLocalizer(settings)
        self._output_writer = output_writer or OutputWriter(settings)
        self._nsfw = nsfw_classifier
        self._gpu_lease = gpu_lease_client or GpuLeaseClient(
            base_url=settings.imagegen_gpu_governor_uri,
            tenant_id=settings.tenant_id,
            worker_id=settings.node_id,
            internal_token=os.getenv("MAAS_INTERNAL_TOKEN", ""),
            max_wait_ms=settings.imagegen_gpu_lease_max_wait_ms,
            poll_ms=settings.imagegen_gpu_lease_poll_ms,
            enabled=settings.imagegen_gpu_lease_enabled,
        )
        self._gpu_residency_lease: GpuLease | None = None
        self._gpu_residency_key: str | None = None
        self._gpu_base_lease: GpuLease | None = None
        self._qos = QosClient(
            base_url=settings.imagegen_qos_uri,
            tenant_id=settings.tenant_id,
            worker_id=settings.node_id,
            internal_token=os.getenv("MAAS_INTERNAL_TOKEN", ""),
            enabled=settings.imagegen_qos_enabled,
        )
        self._telemetry = telemetry
        self._idle_unloads = 0
        self._last_tenant_id = int(settings.tenant_id or 0)
        if self._nsfw is None and settings.imagegen_nsfw and settings.imagegen_nsfw_model_uri:
            self._nsfw = NsfwClassifier(
                self._localizer, settings.imagegen_nsfw_model_uri,
                settings.imagegen_nsfw_model_digest, settings.imagegen_nsfw_threshold)
        self._active_task: str | None = None
        self._qos_gates: dict[str, YieldGate] = {}
        self._draining = False
        self._cancelled: set[str] = set()
        self._progress = 0
        self._base_local: str | None = None
        self._adapter_local: str | None = None
        self._last_adapter_local: str | None = None
        self._loaded_base_digest: str | None = None
        self._loaded_adapter_digest: str | None = None
        self._loaded_at: float | None = None
        self._last_used_at: float | None = None
        self._model_id = ""
        self._task: asyncio.Task | None = None
        self._lease_task: asyncio.Task | None = None
        self._lease_paths: list[Path] = []
        self._last_active_at = time.time()
        self._idle_ttl_s = resolve_idle_ttl(settings.imagegen_idle_ttl_s)
        self._residency_lock = asyncio.Lock()
        self._task_specs: dict[str, WsPayloads.ImageGenTaskSpec] = {}
        self._task_started: dict[str, str] = {}

    @property
    def model_cache(self) -> ModelCache:
        """共享缓存实例（供 GC 使用）。"""
        return self._localizer.cache

    def _record_event(self, event_type: str, reason: str, detail: dict | None = None,
                      tenant_id: int | None = None, lease_id: str | None = None,
                      phase: str | None = None) -> None:
        """尽力上报遥测事件；失败不影响生成。"""
        if self._telemetry is not None:
            self._telemetry.record_event(
                event_type, reason, detail, tenant_id=tenant_id,
                lease_id=lease_id, phase=phase)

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
            "resident_endpoints": 1 if self._engine.ready else 0,
            "cache_hits": cache["hits"], "cache_misses": cache["misses"],
            "cache_evictions": cache["evictions"],
            "idle_unloads": self._idle_unloads,
            "guard_unloads": 0,
        })

    @property
    def is_started(self) -> bool:
        """引擎已初始化（startup 探针）。"""
        return self._engine is not None

    @property
    def is_ready(self) -> bool:
        """base 已加载且可接任务（readiness 探针）。"""
        return self._engine.ready

    def is_loading(self) -> bool:
        """是否正在加载/生成（GC 应跳过）。"""
        return self._active_task is not None

    def idle_seconds(self) -> float:
        """距最近任务活动的秒数。"""
        return max(0.0, time.time() - self._last_active_at)

    async def maybe_unload_idle(self) -> bool:
        """空闲超过阈值时卸载模型；有任务或未加载时跳过。"""
        if self._idle_ttl_s <= 0 or not self._engine.ready:
            return False
        async with self._residency_lock:
            if self._active_task is not None or not self._engine.ready:
                return False
            if self.idle_seconds() < self._idle_ttl_s:
                return False
            return await self._unload_locked("idle_ttl")

    async def heartbeat_gpu_lease(self) -> None:
        """续租 base 与 residency 租约；未持有时跳过。"""
        for lease in (self._gpu_base_lease, self._gpu_residency_lease):
            if lease is None:
                continue
            await asyncio.to_thread(
                self._gpu_lease.heartbeat, lease,
                self._settings.imagegen_gpu_lease_ttl_s)

    async def ensure_worker_base_lease(self) -> None:
        """申请进程级 CUDA context 基础租约。"""
        if (self._gpu_base_lease is not None
                or not self._settings.imagegen_gpu_lease_enabled
                or _gpu_mem_info() is None):
            return
        lease = await asyncio.to_thread(
            self._gpu_lease.acquire,
            f"worker-base:imagegen:{self._settings.node_id}",
            self._settings.imagegen_gpu_base_mb,
            "imagegen-worker", priority=20,
            ttl_seconds=self._settings.imagegen_gpu_lease_ttl_s,
            lease_type="WORKER_BASE")
        self._gpu_base_lease = lease
        logger.info("[IMAGEGEN GPU LEASE] base acquired leaseId=%s mb=%s",
                    getattr(lease, "id", "?"), self._settings.imagegen_gpu_base_mb)

    async def release_worker_base_lease(self, reason: str = "shutdown") -> None:
        """释放进程基础租约。"""
        lease = self._gpu_base_lease
        self._gpu_base_lease = None
        if lease is None:
            return
        try:
            await asyncio.to_thread(self._gpu_lease.release, lease, reason)
            logger.info("[IMAGEGEN GPU LEASE] base released leaseId=%s reason=%s",
                        getattr(lease, "id", "?"), reason)
        except Exception:  # noqa: BLE001 - TTL 兜底
            logger.warning("[IMAGEGEN GPU LEASE] base release failed", exc_info=True)

    async def _ensure_residency_lease(self, spec: WsPayloads.ImageGenTaskSpec,
                                      required_bytes: int) -> bool:
        """确保当前 base 持有 residency 租约；返回是否新申请。"""
        if not self._settings.imagegen_gpu_lease_enabled or required_bytes <= 0:
            return False
        digest = spec.baseDigest or hashlib.sha256(
            spec.baseModelUri.encode("utf-8")).hexdigest()[:16]
        key = f"{digest}"
        if self._gpu_residency_lease is not None and self._gpu_residency_key == key:
            return False
        if self._gpu_residency_lease is not None:
            await self._release_residency("model_switch")
        task_id = f"imagegen:{self._settings.node_id}:{digest}"
        lease = await asyncio.to_thread(
            self._gpu_lease.acquire, task_id, required_bytes // (1024 ** 2),
            "imagegen-worker", priority=50,
            ttl_seconds=self._settings.imagegen_gpu_lease_ttl_s,
            lease_type="RESIDENCY")
        if lease is None:
            return False
        self._gpu_residency_lease = lease
        self._gpu_residency_key = key
        logger.info("[IMAGEGEN GPU LEASE] residency acquired taskId=%s leaseId=%s",
                    task_id, getattr(lease, "id", "?"))
        return True

    async def _release_residency(self, reason: str,
                                 observed_released_mb: int | None = None) -> None:
        """释放 residency 租约；失败由 scheduler TTL reaper 兜底。"""
        lease = self._gpu_residency_lease
        self._gpu_residency_lease = None
        self._gpu_residency_key = None
        if lease is None:
            return
        try:
            await asyncio.to_thread(
                self._gpu_lease.release, lease, reason, observed_released_mb)
            logger.info("[IMAGEGEN GPU LEASE] released leaseId=%s reason=%s observedMb=%s",
                        getattr(lease, "id", "?"), reason, observed_released_mb)
        except Exception:  # noqa: BLE001 - 不覆盖卸载结果
            logger.warning("[IMAGEGEN GPU LEASE] release failed reason=%s",
                           reason, exc_info=True)

    async def unload_model(self, reason: str = "manual") -> bool:
        """手动卸载模型；有在途任务时拒绝，避免中断生成。"""
        async with self._residency_lock:
            if self._active_task is not None:
                logger.warning("[IMAGEGEN UNLOAD] skipped reason=%s (worker busy)", reason)
                return False
            return await self._unload_locked(reason)

    async def _unload_after_oom(self, task_id: str) -> None:
        """GPU OOM 后卸载并校验显存；释放失败时重启进程兜底。"""
        logger.warning("[IMAGEGEN OOM] auto unload model before next task")
        self._draining = True
        async with self._residency_lock:
            try:
                await self._unload_locked("gpu_oom")
            except Exception:  # noqa: BLE001 - 卸载失败仍需报告原错误
                logger.exception("[IMAGEGEN OOM] auto unload failed")
        info = _gpu_mem_info()
        free = info[0] if info else None
        threshold = int(self._settings.imagegen_oom_min_free_mb) * 1024 ** 2
        if free is not None and free < threshold:
            logger.critical(
                "[IMAGEGEN OOM] insufficient free memory after unload freeMiB=%.0f "
                "thresholdMiB=%s taskId=%s; restarting worker",
                free / 1024 ** 2, self._settings.imagegen_oom_min_free_mb, task_id)
            self._stop_leases(task_id)
            if self._settings.imagegen_oom_restart_enabled:
                self._terminate_process()
            else:
                logger.error("[IMAGEGEN OOM] restart disabled; worker remains draining")
            return
        self._draining = False
        logger.info("[IMAGEGEN OOM] recovered freeMiB=%.0f taskId=%s",
                    (free or 0) / 1024 ** 2, task_id)

    def _terminate_process(self) -> None:
        """强制退出，交给容器/节点 supervisor 重启以彻底释放显存。"""
        os._exit(75)

    async def _unload_locked(self, reason: str) -> bool:
        """执行卸载并清理驻留状态；调用方需持有 residency 锁。"""
        if not self._engine.ready:
            self._clear_loaded_state()
            await self._release_residency(reason)
            return True
        used_before = _gpu_used_mb()
        family = getattr(self._engine, "model_family", "sdxl")
        if self._metrics is not None:
            self._metrics.set_state("UNLOADING", self._model_id, self._loaded_base_digest or "",
                                    family)
        started = time.perf_counter()
        try:
            await asyncio.to_thread(self._engine.unload)
        except Exception:  # noqa: BLE001 - 卸载失败保留 LOADED，避免误报 COLD
            if self._metrics is not None:
                self._metrics.observe_unload(time.perf_counter() - started, family, result="failed")
                self._metrics.set_state("LOADED", self._model_id,
                                        self._loaded_base_digest or "", family)
            logger.exception("[IMAGEGEN UNLOAD] failed reason=%s", reason)
            return False
        duration_ms = int((time.perf_counter() - started) * 1000)
        if self._metrics is not None:
            self._metrics.observe_unload(time.perf_counter() - started, family, result="ok")
        model_id = self._model_id
        residency_lease_id = (self._gpu_residency_lease.id
                              if self._gpu_residency_lease is not None else None)
        self._clear_loaded_state()
        used_after = _gpu_used_mb()
        observed_mb = None
        if used_before is not None and used_after is not None:
            observed_mb = max(0, used_before - used_after)
        await self._release_residency(reason, observed_mb)
        logger.info("[IMAGEGEN UNLOAD] reason=%s durationMs=%s releasedMiB=%s",
                    reason, duration_ms, observed_mb)
        if residency_lease_id:
            self._record_event(
                "resident_unloaded", reason,
                {"modelId": model_id, "observedMb": observed_mb},
                self._last_tenant_id, lease_id=residency_lease_id,
                phase="resident_unloaded")
        if reason == "idle_ttl":
            self._idle_unloads += 1
            self._record_event("idle_unload", "idle_ttl",
                               {"taskId": self._active_task, "modelId": model_id,
                                "observedMb": observed_mb}, self._last_tenant_id)
        await self._refresh_capabilities()
        return True

    def _clear_loaded_state(self) -> None:
        """清空模型驻留信息，确保 readiness/capabilities 反映 COLD。"""
        self._base_local = None
        self._adapter_local = None
        self._last_adapter_local = None
        self._loaded_base_digest = None
        self._loaded_adapter_digest = None
        self._loaded_at = None
        self._last_used_at = None
        self._model_id = ""
        if self._metrics is not None:
            self._metrics.set_state("COLD")
            self._metrics.set_idle(0)

    async def _refresh_capabilities(self) -> None:
        """驻留状态变化后重新上报 NODE_REGISTER。"""
        refresh = getattr(self._connector, "refresh_capabilities", None)
        if refresh is not None:
            try:
                await refresh()
            except Exception:  # noqa: BLE001 - 能力刷新失败不影响回收
                logger.warning("[IMAGEGEN CAPS] refresh failed", exc_info=True)

    def publish_metrics(self) -> None:
        """刷新 idle/显存指标；任务执行中 idle 固定为 0。"""
        if self._metrics is None:
            return
        idle = 0.0 if self._active_task is not None else self.idle_seconds()
        self._metrics.set_idle(idle, self._current_model_id())
        try:
            import torch  # noqa: PLC0415
            if torch.cuda.is_available():
                self._metrics.set_memory(
                    torch.cuda.memory_allocated(), torch.cuda.memory_reserved(),
                    source="worker_parent")
        except Exception:  # noqa: BLE001 - 指标失败不影响任务
            pass

    def _current_model_id(self) -> str:
        return getattr(self, "_model_id", "")

    def _touch_metrics(self, model_id: str) -> None:
        self._last_active_at = time.time()
        if self._metrics is not None:
            self._metrics.touch(model_id)
            self._metrics.set_idle(0, model_id)

    def protected_cache_paths(self) -> set[str]:
        """活跃任务使用的缓存路径，GC 不得删除。"""
        return {path for path in (self._base_local, self._adapter_local,
                                  self._last_adapter_local) if path}

    def capabilities(self) -> RuntimeCapabilities:
        """NODE_REGISTER 能力上报（含模型驻留与显存状态）。"""
        actual_mb, peak_mb = _torch_mem_mb()
        return RuntimeCapabilities(
            imageGen=engine_capabilities(
                self._settings, self._engine, self._loaded_base_digest,
                loaded_model_id=self._model_id or None,
                loaded_vram_mb=actual_mb,
                peak_vram_mb=peak_mb,
                loaded_at=_iso_time(self._loaded_at),
                last_used_at=_iso_time(self._last_used_at),
                idle_ttl_seconds=int(self._idle_ttl_s)))

    async def on_assign(self, ctx: Any) -> None:
        """受理任务；参数非法/worker 忙时拒绝。"""
        try:
            spec = WsPayloads.ImageGenTaskSpec.model_validate(ctx.spec)
        except Exception as ex:  # noqa: BLE001 - 校验失败回明确错误
            await self._connector.report_ack(ctx.task_id, False, "invalid imagegen spec")
            await self._connector.report_error(ctx.task_id, ErrorCode.INVALID_PAYLOAD,
                                               "invalid imagegen spec", str(ex))
            return
        async with self._residency_lock:
            if self._draining:
                await self._connector.report_ack(ctx.task_id, False,
                                                 "worker recovering from GPU OOM")
                return
            if self._active_task is not None:
                await self._connector.report_ack(ctx.task_id, False, "worker busy")
                return
            self._active_task = ctx.task_id
            self._last_tenant_id = int(getattr(ctx, "tenant_id", self._settings.tenant_id) or 0)
        self._cancelled.discard(ctx.task_id)
        self._progress = 0
        self._model_id = spec.modelId
        self._task_specs[ctx.task_id] = spec
        self._task_started[ctx.task_id] = datetime.now(timezone.utc).isoformat()
        await asyncio.to_thread(self._report_task_context, ctx.task_id, "loading", 5, False)
        self._touch_metrics(spec.modelId)
        if self._metrics is not None:
            self._metrics.set_inflight(1)
        logger.info("[IMAGEGEN ASSIGN] taskId=%s model=%s base=%s adapter=%s "
                    "promptLen=%s promptSha=%s size=%sx%s steps=%s",
                    ctx.task_id, spec.modelId, spec.baseDigest, spec.adapterDigest,
                    len(spec.prompt), _prompt_sha(spec.prompt), spec.width, spec.height,
                    spec.steps)
        await self._connector.report_ack(ctx.task_id, True)
        self._task = asyncio.create_task(self._execute(ctx.task_id, spec))

    async def on_config(self, params: dict[str, Any]) -> None:
        """处理运行时配置/控制指令（当前支持手动卸载模型）。"""
        action = str((params or {}).get("action") or "").strip().lower()
        if action not in ("unload", "unload_model"):
            logger.debug("[IMAGEGEN CONFIG] ignored params=%s", params)
            return
        reason = str((params or {}).get("reason") or "manual")
        ok = await self.unload_model(reason)
        logger.info("[IMAGEGEN CONFIG] unload reason=%s ok=%s", reason, ok)

    async def on_cancel(self, task_id: str, reason: str) -> None:
        """标记取消；生成线程返回后确认 cancelled。"""
        self._cancelled.add(task_id)
        logger.info("[IMAGEGEN CANCEL] taskId=%s reason=%s", task_id, reason or "cancelled")
        if self._active_task is None:
            await self._connector.report_result(task_id, "cancelled")

    async def wait_for_idle(self) -> None:
        """等待当前任务结束（测试/优雅退出使用）。"""
        task = self._task
        if task is not None:
            await asyncio.shield(task)

    def running_tasks(self) -> list[RunningTask]:
        """在途任务快照（重连对账）。"""
        if self._active_task is None:
            return []
        return [RunningTask(taskId=self._active_task, status="running",
                            progress=self._progress)]

    def node_status_tasks(self) -> list[WsPayloads.GpuTaskUsage]:
        """NODE_STATUS 自上报在途任务，供 serving 续租与 GPU 可见性。"""
        if self._active_task is None:
            return []
        return [WsPayloads.GpuTaskUsage(
            taskId=self._active_task, runtimeType=RuntimeType.IMAGEGEN_WORKER,
            gpuIndex=0, vramUsedBytes=None,
            lastActiveAt=datetime.now(timezone.utc).isoformat())]

    async def _execute(self, task_id: str, spec: WsPayloads.ImageGenTaskSpec) -> None:
        started = time.perf_counter()
        load_started = time.perf_counter()
        task_status = "failed"
        gpu_oom = False
        lease_acquired = False
        try:
            await self._progress_report(task_id, "loading", 5)
            quantized = _is_quantized_adapter(None, spec.adapterUri)
            if quantized and self._settings.imagegen_staged_qwen:
                new_base_local = await asyncio.to_thread(
                    self._localizer.components, spec.baseModelUri, spec.baseDigest)
            else:
                new_base_local = await asyncio.to_thread(
                    self._localizer.base, spec.baseModelUri, spec.baseDigest)
            if spec.adapterUri and spec.adapterDigest:
                self._adapter_local = await asyncio.to_thread(
                    self._localizer.adapter, spec.adapterUri, spec.baseDigest,
                    spec.adapterDigest)
                self._last_adapter_local = self._adapter_local
            base_cached = (self._engine.ready
                           and self._loaded_base_digest == spec.baseDigest)
            if self._engine.ready and not base_cached:
                if not await self._unload_locked("model_switch"):
                    raise EngineUnavailable("unable to unload previous model")
                self._base_local = new_base_local
                self._adapter_local = None
            else:
                self._base_local = new_base_local
            prompt_tokens = await self._assert_prompt_limit(new_base_local, spec)
            adapter_source = spec.adapterUri
            if _is_gguf_adapter(self._adapter_local, adapter_source):
                raise EngineUnavailable("GGUF quantized transformer is not supported")
            if (_is_quantized_adapter(self._adapter_local, adapter_source)
                    and not self._settings.imagegen_staged_qwen):
                raise EngineUnavailable(
                    "quantized transformer requires IMAGEGEN_STAGED_QWEN=true")
            if (_is_quantized_adapter(self._adapter_local, adapter_source)
                    and not self._settings.imagegen_quantized_transformer_enabled):
                raise EngineUnavailable(
                    "quantized transformer loader is disabled until E2E validation")
            await asyncio.to_thread(self._qos_gate, task_id)
            required = self._required_bytes(task_id, spec, prompt_tokens)
            if self._settings.imagegen_gpu_lease_enabled and required:
                lease_acquired = await self._ensure_residency_lease(spec, required)
            self._acquire_leases(task_id)
            if self._is_cancelled(task_id):
                if lease_acquired:
                    await self._release_residency("cancelled_before_load")
                await self._report_cancelled(task_id)
                return
            await self._progress_report(task_id, "loading", 20)
            family = getattr(self._engine, "model_family", "sdxl")
            if not base_cached:
                if self._metrics is not None:
                    self._metrics.set_state("LOADING", spec.modelId, spec.baseDigest, family)
                load_started = time.perf_counter()
                try:
                    model_class = (pipeline_class(self._base_local) or "").lower()
                    host_required = (int(self._settings.imagegen_staged_qwen_host_mb) * 1024 ** 2
                                     if self._settings.imagegen_staged_qwen
                                     and "qwenimage" in model_class else None)
                    _ensure_gpu_capacity(
                        self._base_local, self._settings.imagegen_device,
                        required_bytes=required,
                        headroom_bytes=int(
                            self._settings.imagegen_gpu_headroom_mb) * 1024 ** 2)
                    _ensure_host_capacity(self._base_local, self._settings,
                                          required_bytes=host_required)
                    await asyncio.to_thread(self._engine.load, self._base_local)
                except Exception:
                    if lease_acquired:
                        await self._release_residency("load failed")
                    if self._metrics is not None:
                        self._metrics.observe_load(time.perf_counter() - load_started, family,
                                                   result="failed")
                        self._metrics.set_state("COLD")
                    raise
                if self._metrics is not None:
                    self._metrics.observe_load(time.perf_counter() - load_started, family,
                                               result="ok")
                    self._metrics.set_state("LOADED", spec.modelId, spec.baseDigest, family)
                self._loaded_base_digest = spec.baseDigest
                self._loaded_adapter_digest = None
                self._loaded_at = time.time()
                await self._refresh_capabilities()
                if self._gpu_residency_lease is not None:
                    actual_mb, peak_mb = _torch_mem_mb()
                    self._record_event(
                        "resident_loaded", "model_loaded",
                        {"modelId": spec.modelId, "digest": spec.baseDigest,
                         "residentMb": actual_mb, "peakMb": peak_mb},
                        self._last_tenant_id, lease_id=self._gpu_residency_lease.id,
                        phase="resident_loaded")
            else:
                if self._metrics is not None:
                    self._metrics.observe_load(0.0, family, result="cache_hit")
                if self._loaded_at is None:
                    self._loaded_at = time.time()
                logger.info("[IMAGEGEN CACHE] reuse base digest=%s adapter=%s",
                            spec.baseDigest, spec.adapterDigest)

            adapter_digest = spec.adapterDigest if (
                spec.adapterUri and spec.adapterDigest) else None
            if self._loaded_adapter_digest != adapter_digest:
                self._loaded_adapter_digest = None
                if _is_gguf_adapter(self._adapter_local, spec.adapterUri):
                    raise EngineUnavailable("GGUF quantized transformer is not supported")
                if _is_quantized_adapter(self._adapter_local, spec.adapterUri):
                    await asyncio.to_thread(self._engine.load_quantized_transformer,
                                            self._adapter_local, spec.adapterUri)
                elif self._adapter_local:
                    await asyncio.to_thread(self._engine.load_lora, self._adapter_local)
                else:
                    await asyncio.to_thread(self._engine.unload_lora)
                self._loaded_adapter_digest = adapter_digest
            if self._is_cancelled(task_id):
                await self._report_cancelled(task_id)
                return
            load_ms = 0 if base_cached else int((time.perf_counter() - load_started) * 1000)
            await self._progress_report(task_id, "running", 20, total_steps=spec.steps)
            loop = asyncio.get_running_loop()
            snapshot_steps = self._snapshot_steps(
                spec.steps, spec.snapshotIntervalSteps, spec.snapshotMaxCount) \
                if spec.snapshotEnabled else set()

            def on_step(step: int, total: int, elapsed_ms: int) -> None:
                if self._active_task != task_id:
                    return
                progress = 20 + min(65, max(0, round(65 * step / max(1, total))))
                eta = max(0, round(elapsed_ms / max(1, step) * (total - step) / 1000))
                self._progress = progress
                loop.call_soon_threadsafe(
                    lambda s=step, t=total, p=progress, e=eta: asyncio.create_task(
                        self._safe_progress(task_id, "running", p, s, t, e)))

            def on_snapshot(step: int, total: int, data: bytes,
                            width: int, height: int) -> None:
                if self._is_cancelled(task_id):
                    return
                try:
                    processed, _ = postprocess(
                        data, watermark=spec.postprocess.watermark,
                        nsfw=spec.postprocess.nsfw, settings=self._settings,
                        classifier=self._nsfw)
                except NsfwBlocked:
                    logger.info("[IMAGEGEN SNAPSHOT] skipped by nsfw taskId=%s step=%s",
                                task_id, step)
                    return
                except PostprocessError:
                    logger.warning("[IMAGEGEN SNAPSHOT] postprocess skipped taskId=%s step=%s",
                                   task_id, step, exc_info=True)
                    return
                try:
                    info = self._output_writer.write_snapshot(
                        task_id, spec.outputPrefix, spec.outputBucket, step, processed)
                except OutputError:
                    logger.warning("[IMAGEGEN SNAPSHOT] upload skipped taskId=%s step=%s",
                                   task_id, step, exc_info=True)
                    return
                loop.call_soon_threadsafe(
                    lambda s=step, t=total, i=info: asyncio.create_task(
                        self._safe_snapshot(task_id, s, t, i)))

            hooks = GenerationHooks(
                on_step=on_step,
                snapshot_steps=snapshot_steps if snapshot_steps else None,
                on_snapshot=on_snapshot if snapshot_steps else None,
                cancel_check=lambda: self._is_cancelled(task_id),
                yield_gate=lambda: self._qos_gate(task_id))
            condition_image = None
            if spec.conditionUri:
                if spec.conditionRole and spec.conditionRole != "subject":
                    raise EngineUnavailable("only subject condition is supported")
                condition_path = await asyncio.to_thread(
                    self._localizer.condition, spec.conditionUri, spec.conditionDigest)
                condition_image = Image.open(condition_path).convert("RGB")
            result = await asyncio.to_thread(self._engine.generate, GenerationRequest(
                prompt=spec.prompt, negative_prompt=spec.negativePrompt,
                width=spec.width, height=spec.height, steps=spec.steps, cfg=spec.cfg,
                seed=spec.seed, scheduler=spec.scheduler,
                condition_image=condition_image), hooks)
            if self._is_cancelled(task_id):
                await self._report_cancelled(task_id)
                return
            await self._progress_report(task_id, "postprocessing", 85)
            post_started = time.perf_counter()
            await asyncio.to_thread(
                classify_image, result.data, nsfw=spec.postprocess.nsfw,
                classifier=self._nsfw)
            if self._is_cancelled(task_id):
                await self._report_cancelled(task_id)
                return
            await self._progress_report(task_id, "postprocessing", 90)
            data, watermark_applied = await asyncio.to_thread(
                watermark_image, result.data, watermark=spec.postprocess.watermark,
                settings=self._settings)
            if self._is_cancelled(task_id):
                await self._report_cancelled(task_id)
                return
            await self._progress_report(task_id, "postprocessing", 95)
            postprocess_ms = int((time.perf_counter() - post_started) * 1000)
            output = await asyncio.to_thread(
                self._output_writer.write, task_id, spec.outputPrefix,
                spec.outputBucket, data)
            if self._is_cancelled(task_id):
                await self._report_cancelled(task_id)
                return
            metrics = {
                "loadMs": load_ms,
                "cacheHit": base_cached,
                "inferenceMs": result.inference_ms,
                "postprocessMs": postprocess_ms,
                "width": result.width,
                "height": result.height,
                "seed": result.seed,
                "nsfwBlocked": False,
                "watermarkApplied": watermark_applied,
                "outputBytes": output.size_bytes,
                "tiledVae": result.tiled_vae,
            }
            await self._progress_report(task_id, "postprocessing", 100)
            await self._connector.report_result(
                task_id, "succeeded", output_uri=output.uri, checksum=output.checksum,
                size_bytes=output.size_bytes, metrics=metrics,
                duration_ms=int((time.perf_counter() - started) * 1000))
            self._last_used_at = time.time()
            await self._refresh_capabilities()
            task_status = "succeeded"
            logger.info("[IMAGEGEN RESULT] taskId=%s uri=%s bytes=%s loadMs=%s inferenceMs=%s",
                        task_id, output.uri, output.size_bytes, load_ms, result.inference_ms)
        except GpuLeaseError as ex:
            await self._connector.report_error(
                task_id, ErrorCode.INFERENCE_LOAD_FAILED,
                "GPU lease unavailable", f"{ex.code}: {ex}")
        except EngineHostOOM as ex:
            await self._connector.report_error(task_id, ErrorCode.MEMORY_INSUFFICIENT, str(ex))
        except EngineOOM as ex:
            gpu_oom = True
            _clear_oom_frames(ex)
            await self._connector.report_error(task_id, ErrorCode.GPU_OOM, str(ex))
        except PromptTooLong as ex:
            await self._connector.report_error(task_id, ErrorCode.INVALID_PAYLOAD, str(ex))
        except EngineUnavailable as ex:
            await self._connector.report_error(task_id, ErrorCode.INFERENCE_LOAD_FAILED,
                                               "image engine unavailable", str(ex))
        except NsfwBlocked as ex:
            await self._connector.report_error(task_id, ErrorCode.IMAGE_NSFW_BLOCKED,
                                               "image blocked by NSFW policy", str(ex))
        except PostprocessError as ex:
            await self._connector.report_error(task_id, ErrorCode.INTERNAL_ERROR,
                                               "image postprocess failed", str(ex))
        except OutputError as ex:
            await self._connector.report_error(task_id, ErrorCode.INTERNAL_ERROR,
                                               "image output upload failed", str(ex))
        except asyncio.CancelledError:
            task_status = "cancelled"
            raise
        except Exception as ex:  # noqa: BLE001 - 任务失败必须回收，不得拖垮 worker
            logger.exception("[IMAGEGEN ERROR] taskId=%s", task_id)
            if _is_gpu_oom(ex):
                gpu_oom = True
                _clear_oom_frames(ex)
                await self._connector.report_error(task_id, ErrorCode.GPU_OOM,
                                                   "image generation GPU OOM", str(ex))
            else:
                await self._connector.report_error(task_id, ErrorCode.INTERNAL_ERROR,
                                                   "image generation failed", str(ex))
        finally:
            try:
                await asyncio.to_thread(self._report_task_context, task_id, task_status,
                                        self._progress if task_status != "failed" else 0, True)
            except Exception:  # noqa: BLE001 - 上下文失败不影响回收
                logger.debug("[IMAGEGEN TASK CONTEXT] final report failed taskId=%s", task_id,
                             exc_info=True)
            self._task_specs.pop(task_id, None)
            self._task_started.pop(task_id, None)
            self._qos_gates.pop(task_id, None)
            # 关键：先清空 traceback 深层的引擎/框架局部变量，再卸载。
            # 否则异常帧仍持有 pipe/text_encoder/prompt_embeds，显存不会释放。
            if gpu_oom:
                await self._unload_after_oom(task_id)
            self._stop_leases(task_id)
            self._active_task = None
            self._progress = 0
            self._adapter_local = None
            self._cancelled.discard(task_id)
            self._task = None
            self._touch_metrics(self._current_model_id())
            if self._metrics is not None:
                self._metrics.set_inflight(0)

    async def _assert_prompt_limit(self, base_local: str | Path,
                                   spec: WsPayloads.ImageGenTaskSpec) -> int | None:
        """在加载模型前按 tokenizer 限制 prompt，并返回最大 token 数。"""
        if "qwenimage" not in (pipeline_class(base_local) or "").lower():
            return None
        limit = max(1, int(self._settings.imagegen_max_prompt_tokens))
        counts: list[int] = []
        for label, value in (("prompt", spec.prompt),
                             ("negativePrompt", spec.negativePrompt)):
            count = await asyncio.to_thread(_prompt_tokens, base_local, value)
            if count is not None:
                counts.append(count)
            if count is not None and count > limit:
                raise PromptTooLong(
                    f"{label} 为 {count} tokens，超过上限 {limit} tokens；"
                    "请压缩提示词，保留主体、风格、构图和光线等关键信息。")
        return max(counts) if counts else None

    def _required_bytes(self, task_id: str, spec: WsPayloads.ImageGenTaskSpec,
                        prompt_tokens: int | None) -> int | None:
        """按模型家族/体积返回 residency 准入预算。"""
        model_class = (pipeline_class(self._base_local) or "").lower()
        if self._settings.imagegen_staged_qwen and "qwenimage" in model_class:
            # residency 覆盖模型驻留期间的最大任务档位，避免长任务超出租约。
            return max(int(self._settings.imagegen_staged_qwen_peak_mb),
                       int(self._settings.imagegen_staged_qwen_long_peak_mb)) * 1024 ** 2
        if self._settings.imagegen_staged_z_image and "zimage" in model_class:
            return int(self._settings.imagegen_staged_z_peak_mb) * 1024 ** 2
        # 非 staged 模型同样需要 residency lease，避免被 GPU 治理判为未纳管。
        size_bytes = _path_bytes(self._base_local or "") + _path_bytes(self._adapter_local or "")
        return estimate_budget_from_size_bytes(
            size_bytes, overhead_mb=2048, min_mb=2048, default_mb=2048) * 1024 ** 2

    def _qwen_required_bytes(self, task_id: str, spec: WsPayloads.ImageGenTaskSpec,
                             prompt_tokens: int | None) -> int:
        """按标准/长任务档位返回 Qwen 准入预算。"""
        long_task = (
            int(spec.width) * int(spec.height) > int(self._settings.imagegen_long_resolution_pixels)
            or int(spec.steps) > int(self._settings.imagegen_long_steps)
            or (prompt_tokens is not None
                and prompt_tokens > int(self._settings.imagegen_long_prompt_tokens))
        )
        peak_mb = (self._settings.imagegen_staged_qwen_long_peak_mb
                   if long_task else self._settings.imagegen_staged_qwen_peak_mb)
        logger.info(
            "[IMAGEGEN ADMISSION] taskId=%s model=%s size=%sx%s steps=%s promptTokens=%s "
            "longTask=%s peakMiB=%s headroomMiB=%s",
            task_id, spec.modelId, spec.width, spec.height, spec.steps,
            prompt_tokens, long_task, peak_mb, self._settings.imagegen_gpu_headroom_mb)
        return int(peak_mb) * 1024 ** 2

    def _acquire_leases(self, task_id: str) -> None:
        """为活跃任务写入共享卷 lease，防止其他 worker GC 删除缓存。"""
        cache = self._localizer.cache
        if cache is None:
            return
        self._lease_paths = [Path(p) for p in (self._base_local, self._adapter_local) if p]
        try:
            for path in self._lease_paths:
                cache.acquire_lease(path, self._settings.node_id, task_id=task_id,
                                    ttl_seconds=self._settings.model_cache_lease_ttl_s)
            self._lease_task = asyncio.create_task(self._lease_heartbeat(task_id))
        except Exception:  # noqa: BLE001 - lease 不可用不应阻断生成
            logger.warning("[IMAGEGEN LEASE] acquire failed taskId=%s", task_id, exc_info=True)

    async def _lease_heartbeat(self, task_id: str) -> None:
        """周期续租；任务结束/取消后退出。"""
        interval = max(5, self._settings.model_cache_lease_heartbeat_s)
        try:
            while self._active_task == task_id:
                await asyncio.sleep(interval)
                if self._active_task != task_id:
                    return
                for path in self._lease_paths:
                    await asyncio.to_thread(
                        self._localizer.cache.renew_lease, path, self._settings.node_id,
                        task_id=task_id,
                        ttl_seconds=self._settings.model_cache_lease_ttl_s)
        except asyncio.CancelledError:
            return
        except Exception:  # noqa: BLE001 - 续租失败由 TTL 兜底
            logger.warning("[IMAGEGEN LEASE] heartbeat failed taskId=%s", task_id, exc_info=True)

    def _stop_leases(self, task_id: str) -> None:
        task = self._lease_task
        self._lease_task = None
        if task is not None and not task.done():
            task.cancel()
        cache = self._localizer.cache
        if cache is not None:
            for path in self._lease_paths:
                try:
                    cache.release_lease(path, self._settings.node_id)
                except Exception:  # noqa: BLE001
                    logger.debug("[IMAGEGEN LEASE] release failed taskId=%s path=%s",
                                 task_id, path)
        self._lease_paths = []

    def _qos_gate(self, task_id: str) -> None:
        """在 imagegen 安全点让出；累计预算防止连续 demand 拖死批次。"""
        if not self._settings.imagegen_qos_enabled:
            return
        gate = self._qos_gates.get(task_id)
        if gate is None:
            gate = YieldGate(
                self._qos, "imagegen-worker",
                max_yield_s=self._settings.imagegen_qos_yield_max_s,
                poll_s=self._settings.imagegen_qos_poll_s,
                min_quantum_steps=self._settings.imagegen_qos_min_quantum_steps,
                budget_s=self._settings.imagegen_qos_yield_budget_s,
                window_s=self._settings.imagegen_qos_yield_window_s,
                cooldown_s=self._settings.imagegen_qos_yield_cooldown_s,
                cancel_check=lambda: self._is_cancelled(task_id),
                on_yield=lambda p: self._report_task_context(
                    task_id, "yielding_qos", p or self._progress, False),
                on_resume=lambda p: self._report_task_context(
                    task_id, "running", p or self._progress, False),
            )
            self._qos_gates[task_id] = gate
        gate.checkpoint(self._progress)

    def _report_task_context(self, task_id: str, phase: str, progress: int,
                             finished: bool) -> None:
        """上报任务上下文与实际显存；失败不影响生成。"""
        spec = self._task_specs.get(task_id)
        if spec is None:
            return
        actual, peak = _torch_mem_mb()
        self._gpu_lease.report_task_context({
            "taskId": task_id,
            "runtimeType": "imagegen-worker",
            "workerId": self._settings.node_id,
            "kind": "imagegen",
            "title": "图像生成",
            "subtitle": spec.prompt,
            "phase": phase,
            "progress": max(0, min(100, int(progress))),
            "actualVramMb": actual,
            "peakVramMb": peak,
            "startedAt": self._task_started.get(task_id),
            "finishedAt": datetime.now(timezone.utc).isoformat() if finished else None,
            "refUrl": f"/imagegen?taskId={task_id}",
            "metadata": {
                "模型": spec.modelId,
                "尺寸": f"{spec.width}×{spec.height}",
                "步数": str(spec.steps),
                "Seed": "" if spec.seed is None else str(spec.seed),
            },
        })

    async def _progress_report(self, task_id: str, phase: str, progress: int, *,
                               step: int | None = None, total_steps: int | None = None,
                               eta_seconds: int | None = None) -> None:
        self._progress = progress
        await self._connector.report_progress(
            task_id, phase, progress, step=step, total_steps=total_steps,
            eta_seconds=eta_seconds)
        if self._task_specs.get(task_id) is not None:
            await asyncio.to_thread(self._report_task_context, task_id, phase, progress, False)

    async def _safe_progress(self, task_id: str, phase: str, progress: int,
                             step: int | None = None, total_steps: int | None = None,
                             eta_seconds: int | None = None) -> None:
        """异步上报进度；失败不影响主任务。"""
        if self._active_task != task_id:
            return
        try:
            await self._progress_report(task_id, phase, progress, step=step,
                                        total_steps=total_steps,
                                        eta_seconds=eta_seconds)
        except Exception:  # noqa: BLE001
            logger.debug("[IMAGEGEN PROGRESS] report failed taskId=%s", task_id,
                         exc_info=True)

    async def _safe_snapshot(self, task_id: str, step: int, total_steps: int,
                             info: Any) -> None:
        """异步上报快照元数据；失败不影响主任务。"""
        if self._active_task != task_id:
            return
        try:
            await self._connector.report_snapshot(
                task_id, step=step, total_steps=total_steps, bucket=info.bucket,
                key=info.key, checksum=info.checksum, size_bytes=info.size_bytes)
        except Exception:  # noqa: BLE001
            logger.debug("[IMAGEGEN SNAPSHOT] report failed taskId=%s", task_id,
                         exc_info=True)

    @staticmethod
    def _snapshot_steps(steps: int, interval: int | None, max_count: int | None) -> set[int]:
        """计算自动快照步：30% 后开始，超上限时均匀降采样并保留末尾。"""
        total = max(1, int(steps))
        start = max(1, math.ceil(total * 0.3))
        gap = int(interval) if interval else max(1, min(5, math.ceil(total * 0.2)))
        candidates = list(range(start, total + 1, max(1, gap)))
        limit = max(1, min(30, int(max_count or 12)))
        if len(candidates) > limit:
            if limit == 1:
                candidates = [candidates[-1]]
            else:
                last = len(candidates) - 1
                indexes = [round(i * last / (limit - 1)) for i in range(limit)]
                candidates = [candidates[index] for index in indexes]
        return set(candidates)

    async def _report_cancelled(self, task_id: str) -> None:
        try:
            await asyncio.to_thread(self._engine.unload_lora)
        except Exception:  # noqa: BLE001
            logger.warning("[IMAGEGEN CANCEL] unload lora failed taskId=%s", task_id)
        await self._connector.report_result(task_id, "cancelled")
        logger.info("[IMAGEGEN RESULT] taskId=%s status=cancelled", task_id)

    def _is_cancelled(self, task_id: str) -> bool:
        return task_id in self._cancelled


def _prompt_sha(prompt: str) -> str:
    return hashlib.sha256(prompt.encode("utf-8")).hexdigest()[:12]
