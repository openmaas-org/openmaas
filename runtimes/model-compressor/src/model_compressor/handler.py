# AI-MaaS - AI Model as a Service Platform
# Copyright (c) 2026 清如许 <solomonxu@163.com>
# SPDX-License-Identifier: Apache-2.0

"""TASK_ASSIGN(compressSpec) 处理：M0 dry-run 模拟压缩并产出占位产物。"""

from __future__ import annotations

import asyncio
import hashlib
from datetime import datetime, timezone
import json
import logging
import os
import shutil
import sys
from pathlib import Path
from typing import Any

from maas_runtime.gpu_lease import GpuLease, GpuLeaseClient
from maas_runtime.qos import QosClient, QosScope
from maas_runtime.model_budget import estimate_budget_from_size_bytes
from maas_runtime.protocol import ErrorCode, RunningTask, WsPayloads
from maas_runtime.storage import MinioStorage
from model_compressor.settings import CompressorSettings

logger = logging.getLogger(__name__)


class HostMemoryError(RuntimeError):
    """宿主/容器内存不足，任务应在模型加载前失败。"""


def _read_meminfo() -> dict[str, int]:
    """读取 /proc/meminfo 字节字段。"""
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
    """返回 (current, max, reclaimableFile)。"""
    try:
        current = int(Path("/sys/fs/cgroup/memory.current").read_text().strip())
        raw_max = Path("/sys/fs/cgroup/memory.max").read_text().strip()
        maximum = None if raw_max == "max" else int(raw_max)
        file_cache = shmem = dirty = writeback = 0
        try:
            for line in Path("/sys/fs/cgroup/memory.stat").read_text(encoding="utf-8").splitlines():
                parts = line.split()
                if len(parts) != 2:
                    continue
                if parts[0] == "file":
                    file_cache = int(parts[1])
                elif parts[0] == "shmem":
                    shmem = int(parts[1])
                elif parts[0] == "file_dirty":
                    dirty = int(parts[1])
                elif parts[0] == "file_writeback":
                    writeback = int(parts[1])
        except (OSError, ValueError):
            file_cache = 0
        return current, maximum, max(0, file_cache - shmem - dirty - writeback)
    except (OSError, ValueError):
        return None


def _ensure_host_capacity(source_bytes: int, settings: CompressorSettings) -> None:
    """加载前检查主机与 cgroup 内存，避免 14B 等大模型加载阶段被 OOM kill。"""
    if not settings.memory_guard_enabled or source_bytes <= 0:
        return
    estimate = int(source_bytes * float(settings.host_memory_factor))
    reserve = max(int(settings.host_memory_reserve_mb), int(settings.cgroup_memory_reserve_mb)) * 1024 ** 2
    required = estimate + reserve
    host_available = _read_meminfo().get("MemAvailable")
    cgroup = _read_cgroup_memory()
    cgroup_available = None
    if cgroup is not None and cgroup[1] is not None:
        current, maximum, reclaimable = cgroup
        working = max(0, current - reclaimable)
        cgroup_available = max(0, maximum - working)
    host_short = host_available is not None and host_available < required
    cgroup_short = cgroup_available is not None and cgroup_available < required
    if not host_short and not cgroup_short:
        return
    gib = 1024 ** 3
    details = []
    if host_short:
        details.append(f"主机可用 {host_available / gib:.1f} GiB")
    if cgroup_short:
        details.append(f"容器可用 {cgroup_available / gib:.1f} GiB")
    raise HostMemoryError(
        f"压缩任务未启动：内存不足。预计峰值 {estimate / gib:.1f} GiB，"
        f"安全余量 {reserve / gib:.1f} GiB，最低需要 {required / gib:.1f} GiB；"
        + "；".join(details))


def _gpu_available() -> bool:
    """是否有可用 GPU。"""
    try:
        import torch  # noqa: PLC0415

        return bool(torch.cuda.is_available())
    except Exception:  # noqa: BLE001
        return False


def _free_vram_mb() -> int | None:
    """当前 GPU 空闲显存（MB）；不可用时返回 None。"""
    try:
        import torch  # noqa: PLC0415

        if not torch.cuda.is_available():
            return None
        free_bytes, _ = torch.cuda.mem_get_info()
        return int(free_bytes // (1024 * 1024))
    except Exception:  # noqa: BLE001
        return None


class CompressTaskHandler:
    """压缩任务处理器：实现 SDK 的 RuntimeTaskHandler 契约。"""

    def __init__(self, connector: Any, settings: CompressorSettings, storage: MinioStorage) -> None:
        self._connector = connector
        self._settings = settings
        self._storage = storage
        self._running: dict[str, asyncio.Event] = {}
        self._gpu_lease = GpuLeaseClient(
            base_url=settings.gpu_governor_uri,
            tenant_id=settings.tenant_id,
            worker_id=settings.node_id,
            internal_token=os.getenv("MAAS_INTERNAL_TOKEN", ""),
            max_wait_ms=settings.gpu_lease_max_wait_ms,
            poll_ms=settings.gpu_lease_poll_ms,
            enabled=settings.gpu_lease_enabled,
        )
        self._gpu_job_leases: dict[str, GpuLease] = {}
        self._qos = QosClient(
            base_url=settings.qos_uri, tenant_id=settings.tenant_id,
            worker_id=settings.node_id, internal_token=os.getenv("MAAS_INTERNAL_TOKEN", ""),
            enabled=settings.qos_enabled, ttl_seconds=settings.qos_ttl_s,
            heartbeat_seconds=settings.qos_heartbeat_s)
        self._qos_scope = QosScope(node_id=settings.node_id)
        self._qos_demands: dict[str, Any] = {}
        self._task_specs: dict[str, WsPayloads.CompressSpec] = {}
        self._task_started: dict[str, str] = {}

    async def heartbeat_gpu_leases(self) -> None:
        """续租压缩任务租约。"""
        for lease in list(self._gpu_job_leases.values()):
            await asyncio.to_thread(
                self._gpu_lease.heartbeat, lease, self._settings.gpu_lease_ttl_s)
        for demand in list(self._qos_demands.values()):
            await asyncio.to_thread(self._qos.heartbeat, demand)

    async def on_assign(self, ctx: Any) -> None:
        """受理压缩任务；重复 taskId 拒绝。"""
        spec = WsPayloads.CompressSpec.model_validate(ctx.spec)
        logger.info(
            "[COMPRESSOR TASK ASSIGN] taskId=%s method=%s targetQuant=%s sourceUri=%s outputUri=%s",
            ctx.task_id, spec.method, spec.targetQuant, spec.sourceUri, spec.outputUri)
        if ctx.task_id in self._running:
            await self._connector.report_ack(ctx.task_id, False, "already running")
            return
        await self._connector.report_ack(ctx.task_id, True)
        self._task_specs[ctx.task_id] = spec
        self._task_started[ctx.task_id] = datetime.now(timezone.utc).isoformat()
        await asyncio.to_thread(self._report_task_context, ctx.task_id, "queued", 0, False)
        self._running[ctx.task_id] = asyncio.Event()
        asyncio.create_task(self._execute(ctx, spec))

    async def on_cancel(self, task_id: str, reason: str) -> None:
        """触发取消事件。"""
        event = self._running.get(task_id)
        if event is not None:
            logger.info("[COMPRESSOR TASK CANCEL] taskId=%s reason=%s", task_id, reason)
            event.set()

    def running_tasks(self) -> list[RunningTask]:
        """在途任务快照。"""
        return [RunningTask(taskId=task_id, status="running", progress=0)
                for task_id in self._running]

    async def _execute(self, ctx: Any, spec: WsPayloads.CompressSpec) -> None:
        """执行 dry-run 或真实压缩并上报终态。"""
        cancel = self._running.get(ctx.task_id, asyncio.Event())
        lease: GpuLease | None = None
        qos_demand = None
        task_status = "failed"
        try:
            if not self._settings.dry_run:
                _ensure_host_capacity(int(spec.sourceSizeBytes or 0), self._settings)
            if (spec.method in ("gptq", "awq", "prune") and not self._settings.dry_run
                    and _gpu_available()):
                if self._settings.qos_enabled:
                    idle = await asyncio.to_thread(
                        self._qos.wait_until_idle,
                        self._settings.qos_admission_max_wait_s,
                        scope=self._qos_scope,
                        runtime_type="model-compressor")
                    if not idle:
                        logger.warning("[COMPRESSOR QOS] interactive wait timeout; continue as BATCH")
                qos_demand = await asyncio.to_thread(
                    self._qos.begin, f"compress:{ctx.task_id}", "model-compressor",
                    qos_class="BATCH", scope=self._qos_scope,
                    priority=self._settings.qos_priority, reason="batch-admission")
                if qos_demand is not None:
                    self._qos_demands[ctx.task_id] = qos_demand
                required_mb = estimate_budget_from_size_bytes(
                    int(spec.sourceSizeBytes or 0), default_mb=self._settings.gpu_model_mb,
                    overhead_mb=2048, min_mb=2048)
                lease = await asyncio.to_thread(
                    self._gpu_lease.acquire, f"compress:{ctx.task_id}",
                    required_mb, "model-compressor", priority=40,
                    ttl_seconds=self._settings.gpu_lease_ttl_s, lease_type="TASK",
                    exclusive=True)
                self._gpu_job_leases[ctx.task_id] = lease
                logger.info("[COMPRESSOR GPU LEASE] acquired taskId=%s mb=%s sourceBytes=%s",
                            ctx.task_id, required_mb, spec.sourceSizeBytes)
                free_mb = _free_vram_mb()
                if free_mb is not None and free_mb < required_mb:
                    raise RuntimeError(
                        f"insufficient free VRAM: free={free_mb}MB required={required_mb}MB; "
                        "free the GPU or wait for the lease queue")
                logger.info("[COMPRESSOR GPU FREE] taskId=%s freeMb=%s requiredMb=%s",
                            ctx.task_id, free_mb, required_mb)
            if spec.method in ("gptq", "awq") and not self._settings.dry_run:
                await asyncio.wait_for(self._quantize_compressed(ctx, spec, cancel), ctx.timeout_seconds)
            elif spec.method == "prune" and not self._settings.dry_run:
                await asyncio.wait_for(self._prune(ctx, spec, cancel), ctx.timeout_seconds)
            elif spec.method == "gguf" and not self._settings.dry_run:
                await asyncio.wait_for(self._gguf_quantize(ctx, spec, cancel), ctx.timeout_seconds)
            elif not self._settings.dry_run:
                raise RuntimeError(f"real compression not implemented for method: {spec.method}")
            else:
                await asyncio.wait_for(self._dry_run(ctx, spec, cancel), ctx.timeout_seconds)
            task_status = "succeeded"
        except asyncio.CancelledError:
            task_status = "cancelled"
            logger.info("[COMPRESSOR REPORT RESULT] taskId=%s status=cancelled", ctx.task_id)
            await self._connector.report_result(ctx.task_id, "cancelled")
        except HostMemoryError as exc:
            task_status = "failed"
            logger.error("[COMPRESSOR REPORT ERROR] taskId=%s errorCode=%s errorMessage=%s",
                         ctx.task_id, ErrorCode.MEMORY_INSUFFICIENT, exc)
            await self._connector.report_error(ctx.task_id, ErrorCode.MEMORY_INSUFFICIENT, str(exc))
        except Exception as exc:  # noqa: BLE001 - 兜底为压缩失败
            logger.error("[COMPRESSOR REPORT ERROR] taskId=%s errorCode=%s errorMessage=%s",
                         ctx.task_id, ErrorCode.INTERNAL_ERROR, exc)
            await self._connector.report_error(ctx.task_id, ErrorCode.INTERNAL_ERROR, str(exc))
        finally:
            try:
                await asyncio.to_thread(self._report_task_context, ctx.task_id,
                                        "succeeded" if task_status == "succeeded" else task_status,
                                        100 if task_status == "succeeded" else 0, True)
            except Exception:  # noqa: BLE001 - 上下文失败不影响回收
                logger.debug("[COMPRESSOR TASK CONTEXT] final report failed taskId=%s",
                             ctx.task_id, exc_info=True)
            self._task_specs.pop(ctx.task_id, None)
            self._task_started.pop(ctx.task_id, None)
            self._gpu_job_leases.pop(ctx.task_id, None)
            self._qos_demands.pop(ctx.task_id, None)
            if lease is not None:
                await asyncio.to_thread(self._gpu_lease.release, lease, "finished")
            if qos_demand is not None:
                await asyncio.to_thread(self._qos.release, qos_demand)
            work = Path(self._settings.work_dir) / str(ctx.task_id)
            if task_status == "succeeded" or not self._settings.keep_failed_work:
                shutil.rmtree(work, ignore_errors=True)
            else:
                logger.warning("[COMPRESSOR WORK RETAINED] taskId=%s path=%s status=%s",
                               ctx.task_id, work, task_status)
            self._running.pop(ctx.task_id, None)

    async def _prune(self, ctx: Any, spec: WsPayloads.CompressSpec,
                     cancel: asyncio.Event) -> None:
        """SparseGPT 2:4 剪枝：HF safetensors + 校准集 → 稠密 safetensors。"""
        if not spec.calibrationUri:
            raise RuntimeError("prune requires calibrationUri")
        work = Path(self._settings.work_dir) / str(ctx.task_id)
        shutil.rmtree(work, ignore_errors=True)
        work.mkdir(parents=True, exist_ok=True)
        try:
            await self._connector.report_progress(ctx.task_id, "downloading", 5,
                                                  step=1, total_steps=4)
            src_bucket, src_prefix = MinioStorage.parse_uri(spec.sourceUri)
            src = work / "src"
            if not self._storage.download_prefix(src_bucket, src_prefix, src):
                raise RuntimeError(f"empty source prefix: {spec.sourceUri}")
            cal_bucket, cal_prefix = MinioStorage.parse_uri(spec.calibrationUri)
            calib = work / "calib"
            if not self._storage.download_prefix(cal_bucket, cal_prefix, calib):
                raise RuntimeError(f"empty calibration prefix: {spec.calibrationUri}")
            out = work / "out"
            config = spec.config or {}
            samples = int(config.get("numCalibrationSamples", 32))
            seq_len = int(config.get("maxSeqLength", 512))
            sparsity = float(config.get("sparsityRatio", 0.5))
            mask = str(config.get("maskStructure", "2:4"))
            await self._connector.report_progress(ctx.task_id, "pruning", 30,
                                                  step=2, total_steps=4)
            await self._run_command(
                [sys.executable, "-m", "model_compressor.quantize",
                 "--method", "prune", "--model", str(src), "--calib", str(calib),
                 "--output", str(out), "--samples", str(samples), "--seq-len", str(seq_len),
                 "--sparsity", str(sparsity), "--mask-structure", mask,
                 "--device-map", self._settings.compressor_device_map,
                 "--low-cpu-mem" if self._settings.compressor_low_cpu_mem else "--no-low-cpu-mem"],
                work / "prune.log", cancel, ctx, "pruning", 70, 3)
            output_files = [p for p in out.rglob("*") if p.is_file()]
            model_file = out / "model.safetensors"
            if not output_files or not model_file.is_file() or model_file.stat().st_size == 0:
                raise RuntimeError(
                    f"pruning produced no usable output: {out} (files={len(output_files)}); "
                    f"log={_log_tail(work / 'prune.log')}")
            out_bucket, out_key = MinioStorage.parse_uri(spec.outputUri)
            prefix_key = out_key.rstrip("/") + "/"
            total = 0
            checksum = ""
            await self._connector.report_progress(ctx.task_id, "uploading", 90,
                                                  step=4, total_steps=4)
            self._storage.ensure_bucket(out_bucket)
            for file in sorted(out.rglob("*")):
                if not file.is_file():
                    continue
                rel = file.relative_to(out).as_posix()
                self._storage.upload(out_bucket, prefix_key + rel, file)
                total += file.stat().st_size
                if file.name == "model.safetensors":
                    checksum = _sha256(file)
            output_uri = f"s3://{out_bucket}/{prefix_key}"
            await self._connector.report_result(
                ctx.task_id, "succeeded", output_uri=output_uri, checksum=checksum,
                size_bytes=total,
                metrics={"dryRun": False, "method": "prune",
                         "sparsity": sparsity, "maskStructure": mask,
                         "format": "safetensors", "numCalibrationSamples": samples})
            logger.info("[COMPRESSOR REPORT RESULT] taskId=%s status=succeeded outputUri=%s sizeBytes=%s",
                        ctx.task_id, output_uri, total)
        finally:
            pass  # work dir cleanup is centralized in _execute
    async def _gguf_quantize(self, ctx: Any, spec: WsPayloads.CompressSpec,
                             cancel: asyncio.Event) -> None:
        """真实 GGUF 压缩：HF safetensors → F16 GGUF → Q4_K_M。"""
        work = Path(self._settings.work_dir) / str(ctx.task_id)
        shutil.rmtree(work, ignore_errors=True)
        work.mkdir(parents=True, exist_ok=True)
        try:
            await self._connector.report_progress(ctx.task_id, "downloading", 5,
                                                  step=1, total_steps=4)
            bucket, prefix = MinioStorage.parse_uri(spec.sourceUri)
            src = work / "src"
            names = self._storage.download_prefix(bucket, prefix, src)
            if not names:
                raise RuntimeError(f"empty source prefix: {spec.sourceUri}")
            f16 = work / "model-f16.gguf"
            await self._run_command(
                [sys.executable, self._settings.gguf_converter, str(src),
                 "--outfile", str(f16), "--outtype", "f16"],
                work / "convert.log", cancel, ctx, "converting", 25, 2)
            quant = (spec.targetQuant or "q4_k_m").upper()
            if quant != "Q4_K_M":
                raise RuntimeError(f"unsupported GGUF quant: {quant}")
            quantized = work / f"model-{quant.lower()}.gguf"
            await self._run_command(
                [self._settings.llamacpp_quantize_bin, str(f16), str(quantized), quant],
                work / "quantize.log", cancel, ctx, "quantizing", 65, 3)
            size = quantized.stat().st_size
            checksum = _sha256(quantized)
            await self._connector.report_progress(ctx.task_id, "uploading", 90,
                                                  step=4, total_steps=4)
            out_bucket, out_key = MinioStorage.parse_uri(spec.outputUri)
            prefix_key = out_key.rstrip("/") + "/"
            object_key = prefix_key + quantized.name
            self._storage.ensure_bucket(out_bucket)
            self._storage.upload(out_bucket, object_key, quantized)
            output_uri = f"s3://{out_bucket}/{prefix_key}"
            await self._connector.report_result(
                ctx.task_id, "succeeded", output_uri=output_uri, checksum=checksum,
                size_bytes=size,
                metrics={"dryRun": False, "method": spec.method,
                         "targetQuant": spec.targetQuant or "q4_k_m",
                         "format": "gguf", "outputFile": quantized.name})
            logger.info("[COMPRESSOR REPORT RESULT] taskId=%s status=succeeded outputUri=%s sizeBytes=%s",
                        ctx.task_id, output_uri, size)
        finally:
            pass  # work dir cleanup is centralized in _execute
    async def _quantize_compressed(self, ctx: Any, spec: WsPayloads.CompressSpec,
                                   cancel: asyncio.Event) -> None:
        """GPTQ/AWQ W4A16：HF safetensors + 校准集 → compressed-tensors 制品。"""
        if not spec.calibrationUri:
            raise RuntimeError("gptq requires calibrationUri")
        work = Path(self._settings.work_dir) / str(ctx.task_id)
        shutil.rmtree(work, ignore_errors=True)
        work.mkdir(parents=True, exist_ok=True)
        try:
            await self._connector.report_progress(ctx.task_id, "downloading", 5,
                                                  step=1, total_steps=4)
            src_bucket, src_prefix = MinioStorage.parse_uri(spec.sourceUri)
            src = work / "src"
            if not self._storage.download_prefix(src_bucket, src_prefix, src):
                raise RuntimeError(f"empty source prefix: {spec.sourceUri}")
            cal_bucket, cal_prefix = MinioStorage.parse_uri(spec.calibrationUri)
            calib = work / "calib"
            if not self._storage.download_prefix(cal_bucket, cal_prefix, calib):
                raise RuntimeError(f"empty calibration prefix: {spec.calibrationUri}")
            out = work / "out"
            config = spec.config or {}
            samples = int(config.get("numCalibrationSamples", 32))
            seq_len = int(config.get("maxSeqLength", 512))
            dampening = float(config.get("gptqDampeningFrac", 0.01))
            await self._connector.report_progress(ctx.task_id, "quantizing", 30,
                                                  step=2, total_steps=4)
            await self._run_command(
                [sys.executable, "-m", "model_compressor.quantize",
                 "--method", spec.method,
                 "--model", str(src), "--calib", str(calib), "--output", str(out),
                 "--samples", str(samples), "--seq-len", str(seq_len),
                 "--dampening", str(dampening),
                 "--device-map", self._settings.compressor_device_map,
                 "--low-cpu-mem" if self._settings.compressor_low_cpu_mem else "--no-low-cpu-mem"],
                work / "gptq.log", cancel, ctx, "quantizing", 70, 3)
            output_files = [p for p in out.rglob("*") if p.is_file()]
            model_file = out / "model.safetensors"
            if not output_files or not model_file.is_file() or model_file.stat().st_size == 0:
                raise RuntimeError(
                    f"quantization produced no usable output: {out} (files={len(output_files)}); "
                    f"log={_log_tail(work / 'gptq.log')}")
            out_bucket, out_key = MinioStorage.parse_uri(spec.outputUri)
            prefix_key = out_key.rstrip("/") + "/"
            total = 0
            checksum = ""
            await self._connector.report_progress(ctx.task_id, "uploading", 90,
                                                  step=4, total_steps=4)
            self._storage.ensure_bucket(out_bucket)
            for file in sorted(output_files):
                rel = file.relative_to(out).as_posix()
                self._storage.upload(out_bucket, prefix_key + rel, file)
                total += file.stat().st_size
                if file.name == "model.safetensors":
                    checksum = _sha256(file)
            output_uri = f"s3://{out_bucket}/{prefix_key}"
            await self._connector.report_result(
                ctx.task_id, "succeeded", output_uri=output_uri, checksum=checksum,
                size_bytes=total,
                metrics={"dryRun": False, "method": spec.method,
                         "targetQuant": spec.targetQuant or "int4",
                         "format": "safetensors", "numCalibrationSamples": samples})
            logger.info("[COMPRESSOR REPORT RESULT] taskId=%s status=succeeded outputUri=%s sizeBytes=%s",
                        ctx.task_id, output_uri, total)
        finally:
            pass  # work dir cleanup is centralized in _execute
    def _report_task_context(self, task_id: str, phase: str, progress: int,
                             finished: bool) -> None:
        """上报压缩任务上下文；压缩子进程实际显存暂不上报。"""
        spec = self._task_specs.get(task_id)
        if spec is None:
            return
        self._gpu_lease.report_task_context({
            "taskId": f"compress:{task_id}",
            "runtimeType": "model-compressor",
            "workerId": self._settings.node_id,
            "kind": "compress",
            "title": "模型压缩",
            "subtitle": f"{spec.method} → {spec.targetQuant or 'auto'}",
            "phase": phase,
            "progress": max(0, min(100, int(progress))),
            "actualVramMb": None,
            "peakVramMb": None,
            "startedAt": self._task_started.get(task_id),
            "finishedAt": datetime.now(timezone.utc).isoformat() if finished else None,
            "refUrl": f"/compress/{task_id}",
            "metadata": {
                "方法": spec.method,
                "目标量化": spec.targetQuant or "auto",
                "源地址": spec.sourceUri,
            },
        })

    async def _stop_process(self, proc: asyncio.subprocess.Process) -> None:
        """取消子进程：先 TERM，5 秒不退再 KILL，避免 prune 卡住租约。"""
        if proc.returncode is not None:
            return
        proc.terminate()
        try:
            await asyncio.wait_for(proc.wait(), timeout=5)
        except asyncio.TimeoutError:
            proc.kill()
            await proc.wait()

    async def _run_command(self, cmd: list[str], log_path: Path, cancel: asyncio.Event,
                           ctx: Any, phase: str, progress: int, step: int) -> None:
        """执行子进程；取消时终止，失败时带日志尾部报错。"""
        await self._connector.report_progress(ctx.task_id, phase, progress,
                                              step=step, total_steps=4)
        await asyncio.to_thread(self._report_task_context, ctx.task_id, phase, progress, False)
        log_path.parent.mkdir(parents=True, exist_ok=True)
        proc = None
        try:
            env = os.environ.copy()
            env.setdefault("OMP_NUM_THREADS", "1")
            env.setdefault("MALLOC_ARENA_MAX", "2")
            env.setdefault("PYTORCH_CUDA_ALLOC_CONF", "expandable_segments:True")
            env.setdefault("TOKENIZERS_PARALLELISM", "false")
            with log_path.open("wb") as log:
                proc = await asyncio.create_subprocess_exec(
                    *cmd, stdout=log, stderr=asyncio.subprocess.STDOUT, env=env)
                while True:
                    if cancel.is_set():
                        await self._stop_process(proc)
                        raise asyncio.CancelledError()
                    try:
                        await asyncio.wait_for(proc.wait(), timeout=2)
                        break
                    except asyncio.TimeoutError:
                        continue
            if proc.returncode != 0:
                raise RuntimeError(f"{phase} failed (exit={proc.returncode}): {_log_tail(log_path)}")
        finally:
            if proc is not None and proc.returncode is None:
                proc.kill()
                await proc.wait()

    async def _dry_run(self, ctx: Any, spec: WsPayloads.CompressSpec, cancel: asyncio.Event) -> None:
        """按步模拟压缩，周期上报进度，最后写入占位产物。"""
        steps = max(1, self._settings.dry_run_steps)
        for step in range(steps):
            if cancel.is_set():
                raise asyncio.CancelledError()
            await asyncio.sleep(self._settings.dry_run_step_seconds)
            progress = int((step + 1) * 100 / steps)
            await self._connector.report_progress(
                ctx.task_id, "compress", progress, step=step + 1, total_steps=steps,
                metrics={"method": spec.method, "targetQuant": spec.targetQuant})
            await asyncio.to_thread(self._report_task_context, ctx.task_id, "compress",
                                    progress, False)
        uri, checksum, size = self._write_output(spec)
        await self._connector.report_result(
            ctx.task_id, "succeeded", output_uri=uri, checksum=checksum, size_bytes=size,
            metrics={"dryRun": True, "method": spec.method, "targetQuant": spec.targetQuant})
        logger.info("[COMPRESSOR REPORT RESULT] taskId=%s status=succeeded outputUri=%s sizeBytes=%s",
                    ctx.task_id, uri, size)

    def _write_output(self, spec: WsPayloads.CompressSpec) -> tuple[str, str, int]:
        """写入占位产物到 MinIO，返回 (uri, sha256, size)。"""
        bucket, key = MinioStorage.parse_uri(spec.outputUri)
        payload = json.dumps({
            "sourceUri": spec.sourceUri,
            "method": spec.method,
            "targetQuant": spec.targetQuant,
            "calibrationUri": spec.calibrationUri,
            "config": spec.config,
            "dryRun": True,
        }, ensure_ascii=False).encode("utf-8")
        object_key = key + self._settings.dry_run_output_name
        self._storage.ensure_bucket(bucket)
        self._storage.put_bytes(bucket, object_key, payload)
        return f"s3://{bucket}/{object_key}", hashlib.sha256(payload).hexdigest(), len(payload)


def _sha256(path: Path) -> str:
    digest = hashlib.sha256()
    with path.open("rb") as fh:
        for chunk in iter(lambda: fh.read(1024 * 1024), b""):
            digest.update(chunk)
    return digest.hexdigest()


def _log_tail(path: Path, lines: int = 20) -> str:
    try:
        content = path.read_text(encoding="utf-8", errors="replace").splitlines()
    except OSError:
        return ""
    return " | ".join(content[-lines:])
