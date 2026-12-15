"""model-trainer 作业入口（P3）：以 CLI/容器方式运行一次 LoRA 微调并输出 stdout JSON Lines。

与 WS 运行时（server/handler.py）复用同一 :class:`LoRATrainer`；本入口读取参数/环境，运行后按
``docs/protocol/runtime/job-event.schema.json`` 输出 progress/log/result/error，由 node-agent 采集上报。

用法（由控制面按 trainers.yaml 渲染 command）：
  python -m model_trainer.jobs.unified --model-uri s3://... --dataset-uri s3://... --output-uri s3://... \\
      --method lora --config-json '{"epochs":1,"maxSeqLen":256}'
"""

from __future__ import annotations

import argparse
import json
import logging
import os
import re
import signal
import time
import sys
import threading
import traceback
from pathlib import Path
from typing import Any

from maas_runtime.gpu_lease import GpuLease, GpuLeaseClient
from maas_runtime.qos import QosClient, QosScope
from maas_runtime.job_events import JobEmitter
from maas_runtime.protocol import ErrorCode, WsPayloads
from maas_runtime.storage import MinioStorage
from maas_runtime.training import TrainConfig
from maas_runtime.watchdog import ActivityClock, start_watchdog

from model_trainer.runtime.job_runtime import (
    NullEmitter,
    dist_backend,
    is_rank_zero,
    local_rank,
    materialize_config_files,
    rank_and_world,
)
from model_trainer.jobs.spec import build_job_spec
from model_trainer.training.runner import LoRATrainer
from model_trainer.runtime.preflight import classify_error, describe_preflight, run_preflight
from model_trainer.config.recipes import resolve as resolve_recipe
from model_trainer.config.settings import TrainerSettings

_CANCEL = threading.Event()
_SAVE_EXIT = threading.Event()
_FREEZE = threading.Event()
_QOS_PREEMPT = threading.Event()


def _parse_args() -> argparse.Namespace:
    parser = argparse.ArgumentParser(description="MaaS trainer job")
    parser.add_argument("--model-uri", required=True)
    parser.add_argument("--dataset-uri", required=True)
    parser.add_argument("--output-uri", required=True)
    parser.add_argument("--method", default="lora")
    parser.add_argument("--backend", default="")
    parser.add_argument("--precision", default="")
    parser.add_argument("--config-json", default="{}", help="超参 JSON")
    parser.add_argument("--deepspeed", default="", help="DeepSpeed 配置路径（可选）")
    parser.add_argument("--resume-from", default="", help="检查点恢复来源：s3 uri / latest / 本地目录")
    parser.add_argument("--checkpoint-json", default="", help="检查点策略 JSON（everySteps/everyEpochs/keep）")
    parser.add_argument("--validation-uri", default="", help="验证集 URI（可空）")
    parser.add_argument("--test-uri", default="", help="测试集 URI（可空）")
    return parser.parse_args()


def _apply_thread_limit() -> None:
    """按 MAAS_TORCH_THREADS 限制 torch 线程数（可选；避免与同机服务争抢 CPU）。"""
    raw = os.environ.get("MAAS_TORCH_THREADS", "").strip()
    if not raw:
        return
    try:
        import torch  # noqa: PLC0415

        torch.set_num_threads(max(1, int(raw)))
    except Exception:  # noqa: BLE001 - 无 torch/非法值忽略
        pass


def _handle_sigterm(signum: int, frame: Any) -> None:  # noqa: ARG001
    _CANCEL.set()


def _handle_sigusr1(signum: int, frame: Any) -> None:  # noqa: ARG001
    """SIGUSR1：保存检查点后优雅退出（可续跑）。"""
    _SAVE_EXIT.set()


def _handle_sigusr2(signum: int, frame: Any) -> None:  # noqa: ARG001
    """SIGUSR2：切换就地冻结/恢复。"""
    _FREEZE.clear() if _FREEZE.is_set() else _FREEZE.set()


def main() -> int:
    """运行一次训练作业。"""
    signal.signal(signal.SIGTERM, _handle_sigterm)
    if hasattr(signal, "SIGUSR1"):
        signal.signal(signal.SIGUSR1, _handle_sigusr1)
    if hasattr(signal, "SIGUSR2"):
        signal.signal(signal.SIGUSR2, _handle_sigusr2)
    logging.basicConfig(level=logging.INFO)
    _apply_thread_limit()
    args = _parse_args()
    materialize_config_files()   # 控制面下发的 config_templates 落盘
    rank, world_size = rank_and_world()
    rank0 = is_rank_zero()
    emitter: Any = JobEmitter() if rank0 else NullEmitter()
    if not rank0:
        print(f"[rank {rank}/{world_size}] worker start", flush=True)
    if args.deepspeed:
        print(f"[rank {rank}] deepspeed config={args.deepspeed}", flush=True)
    settings = TrainerSettings()
    try:
        hyperparams = json.loads(args.config_json or "{}")
    except Exception as ex:  # noqa: BLE001 - 非法配置 fail-fast
        emitter.error(f"训练超参 JSON 解析失败: {ex}", code=ErrorCode.INVALID_PAYLOAD)
        return 1
    if not isinstance(hyperparams, dict):
        emitter.error("训练超参必须为 JSON 对象", code=ErrorCode.INVALID_PAYLOAD)
        return 1

    checkpoint_cfg = None
    if args.checkpoint_json:
        try:
            checkpoint_cfg = json.loads(args.checkpoint_json)
        except Exception:  # noqa: BLE001
            checkpoint_cfg = None
    elif isinstance(hyperparams.get("checkpoint"), dict):
        checkpoint_cfg = hyperparams.get("checkpoint")

    pre = run_preflight(backend=args.backend, precision=args.precision)
    if not pre.ok:
        emitter.error(pre.message, code=pre.code)
        return 1
    emitter.log("INFO", describe_preflight(pre))

    spec = build_job_spec(
        model_uri=args.model_uri,
        dataset_uri=args.dataset_uri,
        output_uri=args.output_uri,
        method=args.method,
        backend=args.backend,
        precision=args.precision,
        hyperparams=hyperparams,
        resume_from=args.resume_from,
        validation_uri=args.validation_uri or os.environ.get("MAAS_VALIDATION_URI", ""),
        test_uri=args.test_uri or os.environ.get("MAAS_TEST_URI", ""),
    )
    try:
        config = TrainConfig.from_spec(spec)
        spec_obj = WsPayloads.TrainSpec.model_validate(spec)
    except Exception as ex:  # noqa: BLE001
        emitter.error(f"训练配置解析失败: {ex}", code=ErrorCode.INVALID_PAYLOAD)
        return 1

    storage = MinioStorage(
        endpoint=settings.minio_endpoint,
        access_key=settings.minio_access_key,
        secret_key=settings.minio_secret_key,
        secure=settings.minio_secure,
    )

    _clock = ActivityClock()
    _watchdog_stop = start_watchdog(emitter, _clock) if rank0 else None
    lease_client = GpuLeaseClient(
        base_url=settings.gpu_governor_uri,
        tenant_id=settings.tenant_id,
        worker_id=settings.node_id,
        internal_token=os.getenv("MAAS_INTERNAL_TOKEN", ""),
        max_wait_ms=settings.gpu_lease_max_wait_ms,
        poll_ms=settings.gpu_lease_poll_ms,
        enabled=settings.gpu_lease_enabled,
    )
    lease: GpuLease | None = None
    lease_stop = threading.Event()
    qos = QosClient(
        base_url=settings.qos_uri, tenant_id=settings.tenant_id,
        worker_id=settings.node_id, internal_token=os.getenv("MAAS_INTERNAL_TOKEN", ""),
        enabled=settings.qos_enabled, ttl_seconds=settings.qos_ttl_s,
        heartbeat_seconds=settings.qos_heartbeat_s)
    qos_scope = QosScope(node_id=settings.node_id)
    qos_demand = None
    qos_stop = threading.Event()
    qos_active_since = 0.0

    def qos_preempt() -> bool:
        """交互 demand 持续达到阈值时，请求训练在 step 边界保存并退出。"""
        nonlocal qos_active_since
        if (not settings.qos_enabled or not settings.qos_preempt_enabled
                or "gpu" not in config.mode or _QOS_PREEMPT.is_set()):
            return _QOS_PREEMPT.is_set()
        if not qos.active(scope=qos_scope):
            qos_active_since = 0.0
            return False
        now = time.monotonic()
        if qos_active_since == 0.0:
            qos_active_since = now
        if now - qos_active_since < settings.qos_preempt_min_demand_s:
            return False
        _QOS_PREEMPT.set()
        emitter.log("WARN", "[GPU QOS] interactive demand persisted; checkpoint preempt")
        return True
    if (settings.gpu_lease_enabled and rank0 and "gpu" in config.mode
            and _gpu_available()):
        job_id = os.environ.get("MAAS_JOB_ID") or args.output_uri
        if settings.qos_enabled and not qos.wait_until_idle(
                settings.qos_admission_max_wait_s, scope=qos_scope,
                runtime_type="model-trainer"):
            emitter.log("WARN", "[GPU QOS] 交互 demand 等待超时，训练按 BATCH 继续")
        qos_demand = qos.begin(
            f"training:{job_id}", "model-trainer", qos_class="BATCH",
            scope=qos_scope, priority=settings.qos_priority,
            reason="batch-admission")
        if qos_demand is not None:
            threading.Thread(
                target=_qos_heartbeat, args=(qos, qos_demand, qos_stop),
                name="training-gpu-qos", daemon=True).start()
        required = _training_budget_mb(settings)
        lease = lease_client.acquire(f"training:{job_id}", required, "model-trainer",
                                     priority=40, ttl_seconds=settings.gpu_lease_ttl_s,
                                     lease_type="TASK")
        threading.Thread(
            target=_gpu_lease_heartbeat, args=(lease_client, lease, settings, lease_stop),
            name="training-gpu-lease", daemon=True).start()
        emitter.log("INFO", f"[GPU LEASE] acquired taskId=training:{job_id} requiredMb={required}")

    def progress(phase: str, percent: int, step: int | None, total: int | None,
                 metrics: dict[str, Any] | None) -> None:
        _clock.touch(phase)
        emitter.progress(phase, percent, step=step, total_steps=total, metrics=metrics)

    def log(msg: str) -> None:
        _clock.touch()
        emitter.log("INFO", msg)

    work_dir = Path(settings.train_work_dir) / str(os.getpid())
    base_work = Path(settings.train_work_dir)
    save_exit_file = os.environ.get("MAAS_SAVE_EXIT_FILE", str(base_work / ".save_and_exit"))
    control_file = os.environ.get("MAAS_TRAIN_CONTROL_FILE", str(base_work / "control.json"))
    hp_override_file = os.environ.get("MAAS_HP_OVERRIDE_FILE", str(base_work / "hp_override.json"))
    trainer_id = os.environ.get("MAAS_TRAINER_ID", "")
    binding = resolve_recipe(trainer_id)
    _started_at = time.monotonic()
    _summary = _build_summary(args, config, spec, hyperparams, binding, trainer_id, world_size)
    _log_job_start(emitter, _summary)
    emitter.progress("summary", 0, step=None, total_steps=None, metrics={"summary": _summary})
    def checkpoint_report(**meta: Any) -> None:
        keys = ("step", "epoch", "uri", "sizeBytes", "fileCount", "checksum", "device", "manifest")
        metrics = {k: meta.get(k) for k in keys if meta.get(k) is not None}
        progress("checkpoint", 0, meta.get("step"), None, metrics)

    trainer = LoRATrainer(
        config, storage, work_dir,
        progress=progress, log=log, cancel_event=_CANCEL,
        max_samples=settings.train_max_samples,
        stream_threshold_bytes=settings.train_stream_threshold_mb * 1024 * 1024,
        checkpoint=checkpoint_cfg,
        sampling=hyperparams.get("sampling") if isinstance(hyperparams, dict) else None,
        save_and_exit=_SAVE_EXIT, save_exit_file=save_exit_file,
        freeze_event=_FREEZE, control_file=control_file, hp_override_file=hp_override_file,
        qos_preempt=qos_preempt, checkpoint_report=checkpoint_report,
        main_process=(world_size <= 1 or rank0), deepspeed=args.deepspeed or None,
        model_loader=binding.model_loader, dataset_loader=binding.dataset_loader,
        strategy=binding.strategy,
    )
    emitter.log("INFO", "首次前向/rollout 可能触发 GPU 内核即时编译，期间日志或短暂静默（看门狗会补心跳）")
    try:
        _init_distributed(world_size, rank, force=bool(args.deepspeed))
        artifact = trainer.run(spec_obj)
        if _QOS_PREEMPT.is_set():
            emitter.result("cancelled", metrics={
                "pauseReason": "qos_checkpoint", "checkpointPath": "latest"})
            return 0
        if _CANCEL.is_set():
            emitter.result("cancelled")   # 暂停：保持 paused，便于从检查点续跑
            return 0
        _elapsed = time.monotonic() - _started_at
        try:
            artifact.metrics.setdefault("summary", {**_summary, "result": {
                "outputUri": artifact.uri, "checksum": artifact.checksum,
                "sizeBytes": artifact.size_bytes, "files": len(artifact.files or []),
                "durationMs": int(_elapsed * 1000)}})
        except Exception:  # noqa: BLE001 - 摘要附加失败不阻断
            pass
        emitter.progress("summary", 100, step=None, total_steps=None,
                         metrics={"summary": {**_summary, "result": {
                             "outputUri": artifact.uri, "checksum": artifact.checksum,
                             "sizeBytes": artifact.size_bytes, "files": len(artifact.files or []),
                             "durationMs": int(_elapsed * 1000)}}})
        _log_job_result(emitter, artifact, _elapsed)
        emitter.result("succeeded", output_uri=artifact.uri, checksum=artifact.checksum,
                       size_bytes=artifact.size_bytes, metrics=artifact.metrics)
        return 0
    except Exception as ex:  # noqa: BLE001 - 失败上报
        if _CANCEL.is_set():
            emitter.result("cancelled")
            return 0
        _log_job_failure(emitter, _summary, time.monotonic() - _started_at,
                         _clock.snapshot()[0], ex)
        emitter.error(str(ex), code=classify_error(ex))
        return 1
    finally:
        if _watchdog_stop is not None:
            _watchdog_stop.set()
        _destroy_distributed(world_size)
        lease_stop.set()
        qos_stop.set()
        if lease is not None:
            lease_client.release(lease, "finished")
        if qos_demand is not None:
            qos.release(qos_demand)



_SECRET_KEY_RE = re.compile(
    r"(token|secret|password|passwd|pwd|credential|api[_-]?key|access[_-]?key|private[_-]?key)",
    re.IGNORECASE)


def _redact_value(value: Any) -> Any:
    """递归脱敏：命中密钥类键名的值以 *** 掩码（保留非空提示）。"""
    if isinstance(value, dict):
        out = {}
        for k, v in value.items():
            key = str(k)
            if _SECRET_KEY_RE.search(key) and "tokenizer" not in key.lower():
                out[k] = "***" if v not in (None, "") else v
            else:
                out[k] = _redact_value(v)
        return out
    if isinstance(value, list):
        return [_redact_value(v) for v in value]
    return value


def _redact_hyperparams(hyperparams: dict) -> dict:
    """超参脱敏（token/密钥类掩码）。"""
    return _redact_value(hyperparams or {})


def _env_info() -> dict:
    """作业环境信息（节点/镜像/主机名/GPU，存在才输出）。"""
    keys = {
        "nodeId": "MAAS_NODE_ID",
        "nodeName": "MAAS_NODE_NAME",
        "image": "MAAS_JOB_IMAGE",
        "gpuModel": "MAAS_GPU_MODEL",
        "tenantId": "MAAS_TENANT_ID",
    }
    return {k: os.environ[v] for k, v in keys.items() if os.environ.get(v)}


def _build_summary(args: Any, config: Any, spec: dict, hyperparams: dict, binding: Any,
                   trainer_id: str, world_size: int) -> dict:
    """构建结构化任务摘要（可内嵌 result.metrics.summary，供前端渲染）。"""
    return {
        "jobId": os.environ.get("MAAS_JOB_ID", ""),
        "trainer": trainer_id or "default",
        "method": args.method,
        "strategy": binding.strategy,
        "loaders": {"model": binding.model_loader, "dataset": binding.dataset_loader},
        "model": spec.get("baseModelUri", ""),
        "dataset": spec.get("datasetUri", ""),
        "validationUri": spec.get("validationUri"),
        "testUri": spec.get("testUri"),
        "resumeFrom": spec.get("resumeFrom"),
        "output": spec.get("outputUri", ""),
        "runtime": {"backend": config.mode, "precision": config.precision, "device": config.device,
                    "worldSize": max(1, world_size), "imageSize": config.image_size or None},
        "hyperparams": _redact_hyperparams(hyperparams),
        "env": _env_info(),
    }

def _log_job_start(emitter: JobEmitter, summary: dict) -> None:
    """训练开始前输出任务摘要（结构化 dict → 多行日志），便于核对。"""
    def line(msg: str) -> None:
        emitter.log("INFO", msg)

    line("[JOB START] 训练任务摘要")
    line(f"  任务: jobId={summary['jobId'] or '-'} trainer={summary['trainer']} "
         f"method={summary['method']} strategy={summary['strategy']}")
    line(f"  加载器: model={summary['loaders']['model']} dataset={summary['loaders']['dataset']}")
    line(f"  模型: {summary['model'] or '-'}")
    line(f"  数据集: {summary['dataset'] or '-'}")
    if summary.get("validationUri"):
        line(f"  验证集: {summary['validationUri']}")
    if summary.get("testUri"):
        line(f"  测试集: {summary['testUri']}")
    if summary.get("resumeFrom"):
        line(f"  续跑自: {summary['resumeFrom']}")
    rt = summary["runtime"]
    line(f"  运行: backend={rt['backend']} precision={rt['precision']} device={rt['device']} "
         f"worldSize={rt['worldSize']}")
    if rt.get("imageSize"):
        line(f"  图像尺寸: {rt['imageSize']}")
    env = summary.get("env") or {}
    if env:
        line(f"  环境: {json.dumps(env, ensure_ascii=False)}")
    line(f"  输出: {summary['output'] or '-'}")
    hp = summary.get("hyperparams") or {}
    line(f"  超参: {json.dumps(hp, ensure_ascii=False, default=str)}")


def _log_job_failure(emitter: JobEmitter, summary: dict, elapsed: float, phase: str,
                     error: Exception) -> None:
    """异常时输出失败摘要（资源/用时/最后阶段/错误），便于定位。"""
    def line(msg: str) -> None:
        emitter.log("ERROR", msg)

    line("[JOB FAILED] 训练失败摘要")
    line(f"  任务: jobId={summary.get('jobId') or '-'} trainer={summary.get('trainer')} "
         f"method={summary.get('method')} strategy={summary.get('strategy')}")
    line(f"  资源: model={summary.get('model') or '-'} dataset={summary.get('dataset') or '-'} "
         f"output={summary.get('output') or '-'}")
    env = summary.get("env") or {}
    if env:
        line(f"  环境: {json.dumps(env, ensure_ascii=False)}")
    line(f"  用时: {elapsed:.1f}s 最后阶段: {phase or '-'}")
    line(f"  错误: {error}")
    for chunk in traceback.format_exception(type(error), error, error.__traceback__):
        for text in chunk.rstrip().splitlines():
            line(f"  {text}")


def _log_job_result(emitter: JobEmitter, artifact: Any, elapsed: float) -> None:
    """训练结束后输出产物摘要（URI/校验和/大小/文件/指标/用时），便于了解成果。"""
    def line(msg: str) -> None:
        emitter.log("INFO", msg)

    files = list(getattr(artifact, "files", []) or [])
    line("[JOB RESULT] 训练产物摘要")
    line(f"  产物 URI: {artifact.uri or '-'}")
    line(f"  校验和: {artifact.checksum or '-'} 大小: {artifact.size_bytes or 0} 字节 "
         f"文件数: {len(files)} 用时: {elapsed:.1f}s")
    if files:
        shown = files[:20]
        line(f"  文件: {', '.join(shown)}" + (f" …(+{len(files) - len(shown)})" if len(files) > len(shown) else ""))
    metrics = getattr(artifact, "metrics", None) or {}
    if metrics:
        line(f"  指标: {json.dumps(metrics, ensure_ascii=False, default=str)}")


def _init_distributed(world_size: int, rank: int, force: bool = False) -> None:
    """初始化 torch.distributed；多进程或 DeepSpeed 单进程时（避免 DeepSpeed 走 MPI）。"""
    if world_size <= 1 and not force:
        return
    import torch

    if torch.distributed.is_initialized():
        return
    backend = dist_backend(world_size) or ("nccl" if torch.cuda.is_available() else "gloo")
    os.environ.setdefault("MASTER_ADDR", "127.0.0.1")
    os.environ.setdefault("MASTER_PORT", "29500")
    os.environ.setdefault("RANK", str(rank))
    os.environ.setdefault("WORLD_SIZE", str(max(1, world_size)))
    os.environ.setdefault("LOCAL_RANK", str(local_rank()))
    torch.distributed.init_process_group(backend=backend)
    if backend == "nccl":
        torch.cuda.set_device(local_rank())
    print(f"[rank {rank}/{max(1, world_size)}] distributed init backend={backend}", flush=True)


def _destroy_distributed(world_size: int) -> None:
    """销毁进程组（尽力而为）。"""
    if world_size <= 1:
        return
    try:
        import torch

        if torch.distributed.is_initialized():
            torch.distributed.destroy_process_group()
    except Exception:  # noqa: BLE001
        pass


def _gpu_available() -> bool:
    """是否有可用 GPU。"""
    try:
        import torch  # noqa: PLC0415

        return bool(torch.cuda.is_available())
    except Exception:  # noqa: BLE001
        return False


def _training_budget_mb(settings: TrainerSettings) -> int:
    """单容器训练预算；默认 8GiB，可由 MAAS_GPU_PER_CARD_MB 覆盖。"""
    per_card = int(settings.gpu_per_card_mb or 0)
    if per_card <= 0:
        # 默认按 8GiB 估算单卡训练预算；大模型请显式配置 MAAS_GPU_PER_CARD_MB。
        per_card = 8192
    return max(512, per_card)


def _qos_heartbeat(client: QosClient, demand: Any, stop: threading.Event) -> None:
    """续期 BATCH demand，避免长训练期间过期。"""
    while not stop.wait(max(10, 60)):
        try:
            client.heartbeat(demand)
        except Exception:  # noqa: BLE001 - TTL 兜底
            logger.warning("[GPU QOS] training heartbeat failed", exc_info=True)


def _gpu_lease_heartbeat(client: GpuLeaseClient, lease: GpuLease,
                         settings: TrainerSettings, stop: threading.Event) -> None:
    """独立线程续租训练任务；不依赖事件循环/训练主线程。"""
    while not stop.wait(max(10, settings.gpu_lease_heartbeat_s)):
        try:
            client.heartbeat(lease, settings.gpu_lease_ttl_s)
        except Exception:  # noqa: BLE001 - TTL 兜底
            logging.getLogger(__name__).warning("[GPU LEASE] heartbeat failed", exc_info=True)


if __name__ == "__main__":
    sys.exit(main())
