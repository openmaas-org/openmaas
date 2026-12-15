"""LLaMA-Factory 作业薄封装（ADR-0002 rebuild 路径）。

控制面按 llamafactory 配方以本模块为入口；本模块负责：从 MinIO 下载基模/数据集、生成
LLaMA-Factory 配置与 dataset_info、调用 ``llamafactory-cli train``、上传产物到 MinIO，并按
``docs/protocol/runtime/job-event.schema.json`` 输出 stdout JSON Lines。

用法：``python -m model_trainer.jobs.llamafactory --model-uri s3://... --dataset-uri s3://... \\
    --output-uri s3://... --method lora --config-json '{...}'``
"""

from __future__ import annotations

import argparse
import ast
import json
import logging
import os
import re
import signal
import subprocess
import sys
import threading
import time
from pathlib import Path
from typing import Any

from maas_runtime.job_events import JobEmitter
from maas_runtime.storage import MinioStorage

from model_trainer.training.checkpoint import (
    CheckpointConfig,
    checkpoint_step,
    prune_checkpoints,
    sha256_of_dir,
    resolve_resume,
    upload_checkpoint,
)
from model_trainer.training.state import inspect_checkpoint_state
from model_trainer.training.control import TrainControl
from model_trainer.metrics.report import MetricsReporter, extract_hf_metrics
from model_trainer.jobs.common import dataset_layout, download_dataset, to_alpaca
from model_trainer.config.settings import TrainerSettings

_CANCEL = threading.Event()
_PROC: subprocess.Popen | None = None


def _parse_args() -> argparse.Namespace:
    parser = argparse.ArgumentParser(description="MaaS LLaMA-Factory job")
    parser.add_argument("--model-uri", required=True)
    parser.add_argument("--dataset-uri", required=True)
    parser.add_argument("--output-uri", required=True)
    parser.add_argument("--method", default="lora")
    parser.add_argument("--backend", default="")
    parser.add_argument("--precision", default="")
    parser.add_argument("--config-json", default="{}")
    parser.add_argument("--resume-from", default="")
    return parser.parse_args()


def _handle_sigterm(signum: int, frame: Any) -> None:  # noqa: ARG001
    _CANCEL.set()
    _signal_proc(signal.SIGTERM)


def _signal_proc(sig: int) -> None:
    """向子进程组发信号（LLaMA-Factory 可能派生 worker）。"""
    proc = _PROC
    if proc is None or proc.poll() is not None:
        return
    try:
        os.killpg(os.getpgid(proc.pid), sig)
    except Exception:  # noqa: BLE001 - 非 POSIX 回退单进程
        try:
            proc.send_signal(sig)
        except Exception:  # noqa: BLE001
            pass


_PROGRESS_RE = re.compile(r"(\d+)\s*/\s*(\d+)\s*\[")


def _parse_trainer_metrics(line: str, state: dict[str, int]) -> dict[str, float] | None:
    """解析 HF Trainer 进度条/日志字典，提取 step/total 与指标。"""
    m = _PROGRESS_RE.search(line)
    if m:
        state["step"] = int(m.group(1))
        state["total"] = int(m.group(2))
    if "loss" not in line or "{" not in line:
        return None
    start, end = line.find("{"), line.rfind("}")
    if start < 0 or end <= start:
        return None
    try:
        obj = ast.literal_eval(line[start:end + 1])
    except (SyntaxError, ValueError):
        return None
    if not isinstance(obj, dict):
        return None
    metrics = extract_hf_metrics(obj)
    return metrics or None


def _checkpoint_dirs(out_dir: Path) -> list[tuple[int, Path]]:
    """列出 `checkpoint-{step}` 目录（按 step 升序）。"""
    items: list[tuple[int, Path]] = []
    for p in out_dir.glob("checkpoint-*"):
        if not p.is_dir():
            continue
        step = checkpoint_step(p.name)
        if step > 0:
            items.append((step, p))
    items.sort(key=lambda x: x[0])
    return items


def _upload_latest_checkpoint(storage: MinioStorage, bucket: str, prefix: str,
                              out_dir: Path, uploaded: set[int], keep: int,
                              emitter: JobEmitter,
                              pending: dict[int, tuple[float, float]] | None = None) -> None:
    """把尚未上传的最新 checkpoint 上传到 MinIO（幂等）。"""
    dirs = _checkpoint_dirs(out_dir)
    if not dirs:
        return
    step, path = dirs[-1]
    if step in uploaded:
        return
    if pending is not None:
        # 等待目录写入稳定，避免 LLaMA-Factory 正在写 optimizer/scheduler 时上传半成品。
        now = time.time()
        mtime = max((p.stat().st_mtime for p in path.rglob("*") if p.is_file()), default=0.0)
        first, last = pending.get(step, (now, mtime))
        if mtime != last:
            pending[step] = (now, mtime)
            return
        if now - first < 1.5:
            pending[step] = (first, last)
            return
    try:
        uri = "s3://" + bucket + "/" + upload_checkpoint(
            storage, bucket, prefix, path, step, device="cuda", epoch=None).rstrip("/") + "/"
        if keep > 0:
            prune_checkpoints(storage, bucket, prefix, keep)
        files = [p for p in path.rglob("*") if p.is_file()]
        checksum = sha256_of_dir(path)
        manifest = {
            "step": step,
            "device": "cuda",
            "sha256": checksum,
            "files": sorted(p.relative_to(path).as_posix() for p in files),
            **inspect_checkpoint_state(path),
        }
        emitter.progress("checkpoint", 0, step=step, total_steps=None, metrics={
            "step": step,
            "uri": uri,
            "sizeBytes": sum(p.stat().st_size for p in files),
            "fileCount": len(files),
            "checksum": checksum,
            "device": "cuda",
            "manifest": json.dumps(manifest, ensure_ascii=False),
        })
        uploaded.add(step)
        pending.pop(step, None) if pending is not None else None
        emitter.log("INFO", f"[CTL] 已上传检查点 step={step}")
    except Exception as ex:  # noqa: BLE001 - 上传失败不阻断训练
        emitter.log("WARN", f"[CTL] 检查点上传失败 step={step}: {ex}")


def _start_control_monitor(proc: subprocess.Popen, out_dir: Path, storage: MinioStorage,
                           bucket: str, prefix: str, ckpt: CheckpointConfig,
                           emitter: JobEmitter) -> tuple[threading.Thread, set[int]]:
    """后台控制线程：冻结/恢复、手动保存、周期检查点上传。"""
    ctl = TrainControl(
        control_file=os.environ.get("MAAS_TRAIN_CONTROL_FILE", "/tmp/maas-train/control.json"),
        save_ckpt_file=os.environ.get("MAAS_TRAIN_SAVE_CKPT_FILE", "/tmp/maas-train/save_checkpoint"),
        every_steps=ckpt.every_steps, every_epochs=ckpt.every_epochs, keep=ckpt.keep,
        log=lambda m: emitter.log("INFO", m),
    )
    uploaded: set[int] = set()
    pending: dict[int, tuple[float, float]] = {}
    stopped = threading.Event()

    def loop() -> None:
        frozen = False
        while proc.poll() is None and not stopped.is_set():
            paused = ctl.paused()
            if paused and not frozen:
                _signal_proc(signal.SIGSTOP)
                frozen = True
                emitter.log("INFO", "[CTL] 已冻结 LLaMA-Factory 子进程（保留资源）")
            elif not paused and frozen:
                _signal_proc(signal.SIGCONT)
                frozen = False
                emitter.log("INFO", "[CTL] 已恢复 LLaMA-Factory 子进程")
            if ctl.take_manual_save():
                _upload_latest_checkpoint(storage, bucket, prefix, out_dir, uploaded,
                                          ckpt.keep, emitter, pending)
            # 周期检查点：随子进程落盘增量上传
            _upload_latest_checkpoint(storage, bucket, prefix, out_dir, uploaded,
                                      ckpt.keep, emitter, pending)
            time.sleep(0.5)
        if frozen:
            _signal_proc(signal.SIGCONT)

    thread = threading.Thread(target=loop, name="llamafactory-control", daemon=True)
    thread.start()
    return thread, uploaded


def _cli() -> str:
    """定位 llamafactory-cli（与当前解释器同 bin 目录）。"""
    candidate = Path(sys.executable).parent / "llamafactory-cli"
    return str(candidate) if candidate.exists() else "llamafactory-cli"


def main() -> int:
    """运行一次 LLaMA-Factory 作业。"""
    signal.signal(signal.SIGTERM, _handle_sigterm)
    logging.basicConfig(level=logging.INFO)
    args = _parse_args()
    emitter = JobEmitter()
    reporter = MetricsReporter.from_emitter(emitter, base=20, span=70)
    metric_state = {"step": 0, "total": 0}
    settings = TrainerSettings()
    try:
        hyper = json.loads(args.config_json or "{}")
    except Exception:  # noqa: BLE001
        hyper = {}
    if not isinstance(hyper, dict):
        hyper = {}

    storage = MinioStorage(
        endpoint=settings.minio_endpoint,
        access_key=settings.minio_access_key,
        secret_key=settings.minio_secret_key,
        secure=settings.minio_secure,
    )
    work = Path(settings.train_work_dir) / f"lf-{os.getpid()}"
    model_dir = work / "model"
    data_dir = work / "data"
    out_dir = work / "output"
    data_dir.mkdir(parents=True, exist_ok=True)
    out_dir.mkdir(parents=True, exist_ok=True)
    ckpt = CheckpointConfig.from_spec(hyper.get("checkpoint"))
    o_bucket, o_prefix = MinioStorage.parse_uri(args.output_uri)
    resume_dir = None
    if args.resume_from:
        resume_dir = resolve_resume(storage, o_bucket, o_prefix, args.resume_from,
                                    work / "resume")
        if resume_dir is None:
            emitter.log("WARN", f"[CTL] 检查点恢复失败，回退从头训练: {args.resume_from}")
        else:
            emitter.log("INFO", f"[CTL] 从检查点恢复: {resume_dir}")

    try:
        emitter.progress("model", 5)
        m_bucket, m_prefix = MinioStorage.parse_uri(args.model_uri)
        storage.download_prefix(m_bucket, m_prefix, model_dir)
        emitter.log("INFO", f"基模下载完成 dir={model_dir}")

        emitter.progress("prepare-data", 12)
        d_bucket, d_key = MinioStorage.parse_uri(args.dataset_uri)
        raw_file = download_dataset(storage, d_bucket, d_key, data_dir)
        stage, columns = dataset_layout(raw_file)
        data_file = data_dir / "data.jsonl"
        if stage == "pt" and columns.get("prompt") == "text":
            to_alpaca(raw_file, data_file)   # pt 会丢弃过短样本，转 alpaca SFT 更稳
            stage, columns = "sft", {"prompt": "instruction", "query": "input", "response": "output"}
        else:
            data_file.write_text(raw_file.read_text(encoding="utf-8"), encoding="utf-8")
        info = {"maas": {"file_name": "data.jsonl"}}
        if columns:
            info["maas"]["columns"] = columns
        (data_dir / "dataset_info.json").write_text(json.dumps(info, ensure_ascii=False), encoding="utf-8")
        emitter.log("INFO", f"数据集就绪 stage={stage} samplesCap={settings.train_max_samples}")

        epochs = int(hyper.get("epochs", 3) or 3)
        max_seq = int(hyper.get("maxSeqLen", hyper.get("max_seq_len", 2048)) or 2048)
        lr = float(hyper.get("lr", hyper.get("learningRate", 2e-4)) or 2e-4)
        batch = int(hyper.get("perDeviceBatchSize", hyper.get("per_device_batch_size", 1)) or 1)
        config = {
            "model_name_or_path": str(model_dir),
            "trust_remote_code": True,
            "stage": stage,
            "do_train": True,
            "finetuning_type": "lora",
            "lora_target": "all",
            "template": "qwen",
            "dataset": "maas",
            "dataset_dir": str(data_dir),
            "cutoff_len": max_seq,
            "overwrite_output_dir": True,
            "output_dir": str(out_dir),
            "per_device_train_batch_size": batch,
            "gradient_accumulation_steps": int(hyper.get("gradAccumSteps", 4) or 4),
            "learning_rate": lr,
            "num_train_epochs": epochs,
            "lr_scheduler_type": "cosine",
            "logging_steps": 1,
            "save_strategy": ("steps" if ckpt.every_steps > 0
                              else "epoch" if ckpt.every_epochs > 0 else "no"),
            "save_steps": (ckpt.every_steps if ckpt.every_steps > 0 else 500),
            "save_total_limit": ckpt.keep,
            "bf16": True,
            "report_to": "none",
        }
        if resume_dir is not None:
            config["resume_from_checkpoint"] = str(resume_dir)
            config["overwrite_output_dir"] = False
        if settings.train_max_samples > 0:
            config["max_samples"] = settings.train_max_samples
        cfg_path = work / "llamafactory.yaml"
        cfg_path.write_text(json.dumps(config, ensure_ascii=False, indent=2), encoding="utf-8")

        emitter.progress("train", 20)
        global _PROC
        _PROC = subprocess.Popen(  # noqa: S603
            [_cli(), "train", str(cfg_path)],
            stdout=subprocess.PIPE, stderr=subprocess.STDOUT, text=True, bufsize=1,
            start_new_session=True)
        assert _PROC.stdout is not None
        monitor, uploaded = _start_control_monitor(_PROC, out_dir, storage, o_bucket,
                                                   o_prefix, ckpt, emitter)
        for line in _PROC.stdout:
            text = line.rstrip()
            if text:
                emitter.log("INFO", text)
                metrics = _parse_trainer_metrics(text, metric_state)
                if metrics:
                    reporter.report(metric_state["step"], metric_state["total"], metrics)
        code = _PROC.wait()
        reporter.flush()
        monitor.join(timeout=2)
        _upload_latest_checkpoint(storage, o_bucket, o_prefix, out_dir, uploaded,
                                  ckpt.keep, emitter, pending)
        if _CANCEL.is_set():
            emitter.result("cancelled")
            return 0
        if code != 0:
            emitter.error(f"llamafactory exited with code {code}")
            return 1

        emitter.progress("upload", 90)
        storage.ensure_bucket(o_bucket)
        count = 0
        for file in sorted(p for p in out_dir.rglob("*") if p.is_file()):
            rel = file.relative_to(out_dir).as_posix()
            if any(part.startswith("checkpoint-") for part in Path(rel).parts):
                continue
            storage.upload(o_bucket, f"{o_prefix.rstrip('/')}/adapter/{rel}", file)
            count += 1
        emitter.progress("cleanup", 99)
        emitter.result("succeeded", output_uri=args.output_uri,
                       metrics={"mode": "rocm-gpu", "precision": "bf16",
                                "files": count, "trainRuntime": "llamafactory"})
        return 0
    except Exception as ex:  # noqa: BLE001
        if _CANCEL.is_set():
            emitter.result("cancelled")
            return 0
        emitter.error(str(ex))
        return 1


if __name__ == "__main__":
    sys.exit(main())
