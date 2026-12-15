# AI-MaaS - AI Model as a Service Platform
# Copyright (c) 2026 清如许 <solomonxu@163.com>
# SPDX-License-Identifier: Apache-2.0

"""TASK_ASSIGN(trainSpec) 处理：M0 dry-run 模拟训练并产出占位产物。"""

from __future__ import annotations

import asyncio
import hashlib
import json
import logging
import os
import signal
import threading
import time
from pathlib import Path
from typing import Any

from maas_runtime.device import device_info
from maas_runtime.gpu_lease import GpuLease, GpuLeaseClient
from maas_runtime.protocol import ErrorCode, RunningTask, RuntimeType, WsPayloads
from maas_runtime.storage import MinioStorage
from maas_runtime.training import TrainConfig
from model_trainer.training.runner import LoRATrainer, training_deps_available
from model_trainer.config.settings import TrainerSettings

logger = logging.getLogger(__name__)


def _classify_error(exc: BaseException) -> ErrorCode:
    """把训练异常归类为可本地化的运行时错误码。"""
    name = type(exc).__name__.lower()
    text = str(exc) or ""
    low = text.lower()
    if "outofmemory" in name or "out of memory" in low or "cuda oom" in low:
        return ErrorCode.GPU_OOM
    if isinstance(exc, ImportError) or "no module named" in low or "请安装" in text:
        return ErrorCode.TRAINING_ENV_UNSUPPORTED
    if isinstance(exc, (ValueError, FileNotFoundError, RuntimeError)) and any(
        token in text for token in ("数据集", "数据为空", "jsonl", "split", "样本", "字段", "缺少")
    ):
        return ErrorCode.DATASET_INVALID
    return ErrorCode.TRAINING_FAILED

# 控制信号事件（容器内 SIGUSR1=保存并退出、SIGUSR2=就地冻结/恢复；SIGTERM/INT 由 main 处理为取消）
_SAVE_EXIT = threading.Event()
_FREEZE = threading.Event()

# 控制文件默认路径（与 node-service 下发的容器内路径一致）
_CONTROL_FILE = os.environ.get("MAAS_TRAIN_CONTROL_FILE", "/tmp/maas-train/control.json")
_HP_OVERRIDE_FILE = os.environ.get("MAAS_TRAIN_HP_OVERRIDE_FILE", "/tmp/maas-train/hp_override.json")


def install_signal_handlers() -> None:
    """注册 SIGUSR1（保存并退出）/ SIGUSR2（就地冻结/恢复）处理（非 POSIX 平台忽略）。"""
    if hasattr(signal, "SIGUSR1"):
        signal.signal(signal.SIGUSR1, lambda *_: _SAVE_EXIT.set())
    if hasattr(signal, "SIGUSR2"):
        signal.signal(signal.SIGUSR2, lambda *_: _FREEZE.set() if not _FREEZE.is_set() else _FREEZE.clear())


def _now_iso() -> str:
    """当前时间 ISO8601（UTC）。"""
    from datetime import datetime, timezone

    return datetime.now(timezone.utc).isoformat()


class _WsLogHandler(logging.Handler):
    """把 WARNING/ERROR 级日志转发为 TASK_LOG（供前端高亮与解释）。"""

    def __init__(self, connector: Any, task_id: str, loop: Any) -> None:
        super().__init__(level=logging.WARNING)
        self._connector = connector
        self._task_id = task_id
        self._loop = loop

    def emit(self, record: logging.LogRecord) -> None:
        try:
            message = record.getMessage()
            asyncio.run_coroutine_threadsafe(
                self._connector.report_log(self._task_id, record.levelname, message), self._loop)
        except Exception:  # noqa: BLE001 - 日志转发失败不影响训练
            pass


def _gpu_available() -> bool:
    """是否有可用 GPU。"""
    try:
        import torch  # noqa: PLC0415

        return bool(torch.cuda.is_available())
    except Exception:  # noqa: BLE001
        return False


def _training_required_mb(spec: WsPayloads.TrainSpec, settings: TrainerSettings) -> int:
    """训练任务整卡预算；默认按单卡总量减 1GiB。"""
    count = max(1, int(spec.gpuCount or 1))
    per_card = int(settings.gpu_per_card_mb or 0)
    if per_card <= 0:
        try:
            import torch  # noqa: PLC0415

            free, total = torch.cuda.mem_get_info(0)
            per_card = max(1024, (int(total) - 1024 * 1024 * 1024) // (1024 ** 2))
        except Exception:  # noqa: BLE001
            per_card = 8192
    return count * max(512, per_card)


class TrainTaskHandler:
    """训练任务处理器：实现 SDK 的 RuntimeTaskHandler 契约。"""

    def __init__(self, connector: Any, settings: TrainerSettings, storage: MinioStorage) -> None:
        self._connector = connector
        self._settings = settings
        self._storage = storage
        self._running: dict[str, asyncio.Event] = {}
        self._save_events: dict[str, threading.Event] = {}
        # GPU 任务占用自上报（M1-④）：taskId → {gpuIndex, vramUsedBytes, lastActiveAt}
        self._task_meta: dict[str, dict[str, Any]] = {}
        self._gpu_lease = GpuLeaseClient(
            base_url=settings.gpu_governor_uri,
            tenant_id=settings.tenant_id,
            worker_id=settings.node_id,
            internal_token=os.getenv("MAAS_INTERNAL_TOKEN", ""),
            max_wait_ms=settings.gpu_lease_max_wait_ms,
            poll_ms=settings.gpu_lease_poll_ms,
            enabled=settings.gpu_lease_enabled,
        )
        self._gpu_base_lease: GpuLease | None = None
        self._gpu_job_leases: dict[str, GpuLease] = {}

    async def ensure_worker_base_lease(self) -> None:
        """申请训练进程基础 CUDA context 租约。"""
        if (self._gpu_base_lease is not None or not self._settings.gpu_lease_enabled
                or not _gpu_available()):
            return
        self._gpu_base_lease = await asyncio.to_thread(
            self._gpu_lease.acquire, f"worker-base:training:{self._settings.node_id}",
            self._settings.gpu_base_mb, "model-trainer", priority=20,
            ttl_seconds=self._settings.gpu_lease_ttl_s, lease_type="WORKER_BASE")
        logger.info("[TRAINER GPU LEASE] base acquired leaseId=%s",
                    getattr(self._gpu_base_lease, "id", "?"))

    async def release_worker_base_lease(self) -> None:
        """释放训练进程基础租约。"""
        lease = self._gpu_base_lease
        self._gpu_base_lease = None
        if lease is not None:
            await asyncio.to_thread(self._gpu_lease.release, lease, "shutdown")

    async def heartbeat_gpu_lease(self) -> None:
        """续租基础与训练任务租约。"""
        leases = list(self._gpu_job_leases.values())
        if self._gpu_base_lease is not None:
            leases.append(self._gpu_base_lease)
        for lease in leases:
            await asyncio.to_thread(
                self._gpu_lease.heartbeat, lease, self._settings.gpu_lease_ttl_s)

    async def on_assign(self, ctx: Any) -> None:
        """受理训练任务；重复 taskId 拒绝。"""
        spec = WsPayloads.TrainSpec.model_validate(ctx.spec)
        logger.info(
            "[TRAINER TASK ASSIGN] taskId=%s method=%s baseModelUri=%s datasetUri=%s outputUri=%s",
            ctx.task_id, spec.method, spec.baseModelUri, spec.datasetUri, spec.outputUri)
        if ctx.task_id in self._running:
            await self._connector.report_ack(ctx.task_id, False, "already running")
            return
        await self._connector.report_ack(ctx.task_id, True)
        self._running[ctx.task_id] = asyncio.Event()
        self._save_events[ctx.task_id] = threading.Event()
        self._task_meta[ctx.task_id] = {"gpuIndex": 0, "vramUsedBytes": 0,
                                        "lastActiveAt": _now_iso()}
        asyncio.create_task(self._execute(ctx, spec))

    async def on_cancel(self, task_id: str, reason: str) -> None:
        """触发取消事件。"""
        event = self._running.get(task_id)
        if event is not None:
            logger.info("[TRAINER TASK CANCEL] taskId=%s reason=%s", task_id, reason)
            event.set()

    async def on_config(self, params: dict[str, Any]) -> None:
        """处理 CONFIG_UPDATE：手动保存检查点等控制指令。"""
        if not isinstance(params, dict):
            return
        command = params.get("command")
        task_id = params.get("taskId")
        if command == "save_checkpoint" and task_id in self._save_events:
            self._save_events[task_id].set()
            logger.info("[TRAINER MANUAL SAVE] taskId=%s 已请求保存检查点", task_id)

    def request_shutdown(self) -> None:
        """收到 SIGTERM/SIGINT：请求所有任务在完成当前 step 后停止并保存。"""
        logger.info("[TRAINER SHUTDOWN] 收到终止信号，等待在途任务完成当前 step 并保存")
        for event in self._running.values():
            event.set()

    def running_tasks(self) -> list[RunningTask]:
        """在途任务快照。"""
        return [RunningTask(taskId=task_id, status="running", progress=0)
                for task_id in self._running]

    def node_status_tasks(self) -> list[WsPayloads.GpuTaskUsage]:
        """GPU 任务占用自上报（M1-④）：runningTasks + gpuIndex/vramUsedBytes/lastActiveAt。"""
        usages: list[WsPayloads.GpuTaskUsage] = []
        for task_id in self._running:
            meta = self._task_meta.get(task_id, {})
            usages.append(WsPayloads.GpuTaskUsage(
                taskId=task_id, runtimeType=RuntimeType.MODEL_TRAINER,
                gpuIndex=int(meta.get("gpuIndex", 0)),
                vramUsedBytes=int(meta.get("vramUsedBytes", 0) or 0),
                lastActiveAt=meta.get("lastActiveAt")))
        return usages

    def touch_task(self, task_id: str) -> None:
        """刷新任务的最近活跃时间与显存占用（训练 step 调用）。"""
        meta = self._task_meta.get(task_id)
        if meta is None:
            return
        meta["lastActiveAt"] = _now_iso()
        try:
            import torch  # noqa: PLC0415

            if torch.cuda.is_available():
                meta["gpuIndex"] = int(torch.cuda.current_device())
                meta["vramUsedBytes"] = int(torch.cuda.memory_allocated())
        except Exception:  # noqa: BLE001 - 无 torch/CPU 时忽略
            pass

    async def _execute(self, ctx: Any, spec: WsPayloads.TrainSpec) -> None:
        """解析设备/配置并执行：dry-run 或真实 LoRA（依赖缺失时回退 dry-run）。"""
        cancel = self._running.get(ctx.task_id, asyncio.Event())
        config = TrainConfig.from_spec(spec.model_dump())
        logger.info("[TRAINER DEVICE] taskId=%s backend=%s device=%s precision=%s info=%s",
                    ctx.task_id, config.backend, config.device, config.precision,
                    device_info(config.device))
        use_real = config.device != "dry-run" and training_deps_available()
        if config.device != "dry-run" and not use_real:
            logger.warning("[TRAINER NOTICE] taskId=%s 训练依赖缺失，回退 dry-run", ctx.task_id)
        lease: GpuLease | None = None
        try:
            if use_real and _gpu_available():
                required = _training_required_mb(spec, self._settings)
                lease = await asyncio.to_thread(
                    self._gpu_lease.acquire, f"training:{ctx.task_id}", required,
                    "model-trainer", priority=40,
                    ttl_seconds=self._settings.gpu_lease_ttl_s, lease_type="TASK")
                self._gpu_job_leases[ctx.task_id] = lease
                logger.info("[TRAINER GPU LEASE] acquired taskId=%s requiredMb=%s",
                            ctx.task_id, required)
            coro = (self._real_run(ctx, spec, cancel, config) if use_real
                    else self._dry_run(ctx, spec, cancel, config))
            await asyncio.wait_for(coro, ctx.timeout_seconds)
        except asyncio.CancelledError:
            logger.info("[TRAINER REPORT RESULT] taskId=%s status=cancelled", ctx.task_id)
            await self._connector.report_result(ctx.task_id, "cancelled")
        except Exception as exc:  # noqa: BLE001 - 兜底为训练失败
            code = _classify_error(exc)
            logger.error("[TRAINER REPORT ERROR] taskId=%s errorCode=%s errorMessage=%s",
                         ctx.task_id, code, exc)
            await self._connector.report_error(ctx.task_id, code, str(exc))
        finally:
            self._gpu_job_leases.pop(ctx.task_id, None)
            if lease is not None:
                await asyncio.to_thread(self._gpu_lease.release, lease, "finished")
            self._running.pop(ctx.task_id, None)
            self._save_events.pop(ctx.task_id, None)
            self._task_meta.pop(ctx.task_id, None)

    async def _real_run(self, ctx: Any, spec: WsPayloads.TrainSpec,
                        cancel: asyncio.Event, config: TrainConfig) -> None:
        """真实 LoRA 训练（阻塞逻辑放线程，避免心跳停发）。"""
        loop = asyncio.get_running_loop()
        work_dir = Path(self._settings.train_work_dir) / str(ctx.task_id)
        started = time.monotonic()

        def progress(phase: str, percent: int, step: int | None = None,
                     total: int | None = None,
                     metrics: dict | None = None) -> None:
            enriched = dict(metrics) if metrics else None
            if phase == "train" and step and total:
                elapsed = time.monotonic() - started
                enriched = enriched or {}
                enriched["elapsedSeconds"] = round(elapsed, 1)
                enriched["etaSeconds"] = round(elapsed * (total - step) / step, 1)
            asyncio.run_coroutine_threadsafe(
                self._connector.report_progress(
                    ctx.task_id, phase, percent, step=step, total_steps=total, metrics=enriched),
                loop)
            self.touch_task(ctx.task_id)

        def log(msg: str) -> None:
            logger.info("[TRAINER LORA] %s", msg)
            asyncio.run_coroutine_threadsafe(
                self._connector.report_log(ctx.task_id, "INFO", msg), loop)

        hyper = spec.hyperparams if isinstance(spec.hyperparams, dict) else {}
        sampling = hyper.get("sampling") if isinstance(hyper, dict) else None
        ckpt = dict(hyper.get("checkpoint") or {}) if isinstance(hyper, dict) else {}
        ckpt.setdefault("everySteps", self._settings.train_ckpt_every_steps)
        ckpt.setdefault("everyEpochs", self._settings.train_ckpt_every_epochs)
        ckpt.setdefault("keep", self._settings.train_ckpt_keep)
        def checkpoint_report(**meta: Any) -> None:
            keys = ("step", "epoch", "uri", "sizeBytes", "fileCount", "checksum", "device", "manifest")
            metrics = {k: meta.get(k) for k in keys if meta.get(k) is not None}
            progress("checkpoint", 0, meta.get("step"), None, metrics)

        save_exit_file = os.environ.get("MAAS_SAVE_EXIT_FILE", str(work_dir / ".save_and_exit"))
        trainer = LoRATrainer(
            config, self._storage, work_dir, progress=progress, log=log,
            cancel_event=cancel, max_samples=self._settings.train_max_samples,
            sampling=sampling, checkpoint=ckpt,
            save_event=self._save_events.get(ctx.task_id),
            save_and_exit=_SAVE_EXIT, save_exit_file=save_exit_file,
            freeze_event=_FREEZE, control_file=_CONTROL_FILE,
            hp_override_file=_HP_OVERRIDE_FILE, checkpoint_report=checkpoint_report)
        artifact = None
        ws_handler = _WsLogHandler(self._connector, ctx.task_id, loop)
        logging.getLogger().addHandler(ws_handler)
        try:
            artifact = await asyncio.to_thread(trainer.run, spec)
        finally:
            logging.getLogger().removeHandler(ws_handler)
        if cancel.is_set():
            raise asyncio.CancelledError()
        await self._connector.report_result(
            ctx.task_id, "succeeded", output_uri=artifact.uri,
            checksum=artifact.checksum or None, size_bytes=artifact.size_bytes,
            metrics=artifact.metrics)
        logger.info("[TRAINER REPORT RESULT] taskId=%s status=succeeded outputUri=%s files=%s",
                    ctx.task_id, artifact.uri, artifact.files)


    async def _dry_run(self, ctx: Any, spec: WsPayloads.TrainSpec, cancel: asyncio.Event,
                       config: TrainConfig) -> None:
        """按步模拟训练，周期上报进度，最后写入占位产物。"""
        steps = max(1, self._settings.dry_run_steps)
        for step in range(steps):
            if cancel.is_set():
                raise asyncio.CancelledError()
            await asyncio.sleep(self._settings.dry_run_step_seconds)
            progress = int((step + 1) * 100 / steps)
            await self._connector.report_progress(
                ctx.task_id, "train", progress, step=step + 1, total_steps=steps,
                metrics={"loss": round(1.0 / (step + 1), 4), "method": spec.method})
            self.touch_task(ctx.task_id)
        uri, checksum, size = self._write_output(spec)
        await self._connector.report_result(
            ctx.task_id, "succeeded", output_uri=uri, checksum=checksum, size_bytes=size,
            metrics={"dryRun": True, "mode": config.mode, "precision": config.precision,
                     "files": [self._settings.dry_run_output_name]})
        logger.info("[TRAINER REPORT RESULT] taskId=%s status=succeeded outputUri=%s checksum=%s sizeBytes=%s mode=%s",
                    ctx.task_id, uri, checksum, size, config.mode)

    def _write_output(self, spec: WsPayloads.TrainSpec) -> tuple[str, str, int]:
        """写入占位产物到 MinIO，返回 (uri, sha256, size)。"""
        bucket, key = MinioStorage.parse_uri(spec.outputUri)
        payload = json.dumps({
            "baseModelUri": spec.baseModelUri,
            "datasetUri": spec.datasetUri,
            "method": spec.method,
            "hyperparams": spec.hyperparams,
            "dryRun": True,
        }, ensure_ascii=False).encode("utf-8")
        object_key = key + self._settings.dry_run_output_name
        self._storage.ensure_bucket(bucket)
        self._storage.put_bytes(bucket, object_key, payload)
        return f"s3://{bucket}/{object_key}", hashlib.sha256(payload).hexdigest(), len(payload)
