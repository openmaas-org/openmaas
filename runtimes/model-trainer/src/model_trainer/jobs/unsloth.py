# AI-MaaS - AI Model as a Service Platform
# Copyright (c) 2026 清如许 <solomonxu@163.com>
# SPDX-License-Identifier: Apache-2.0

"""Unsloth 作业薄封装（NVIDIA 单卡 LoRA/QLoRA）。

- 从 MinIO 下载基模/数据集，统一转换为 ``{"text": ...}`` JSONL；
- 使用 ``unsloth.FastLanguageModel`` 加载模型并注入 LoRA；
- 复用共享控制回调（暂停/恢复、取消、手动/周期检查点、动态 lr、续训）；
- 产物上传 ``{output}/adapter/``，检查点上传 ``{output}/checkpoints/step_*``。

用法：``python -m model_trainer.jobs.unsloth --model-uri s3://... --dataset-uri s3://... \\
    --output-uri s3://... --method lora --config-json '{...}'``
"""

from __future__ import annotations

import argparse
import json
import logging
import os
import signal
import sys
import threading
from pathlib import Path
from types import SimpleNamespace
from typing import Any

from maas_runtime.job_events import JobEmitter
from maas_runtime.storage import MinioStorage

from model_trainer.training.checkpoint import CheckpointConfig, resolve_resume
from model_trainer.jobs.common import download_dataset
from model_trainer.metrics.report import MetricsReporter
from model_trainer.config.settings import TrainerSettings
from model_trainer.training.strategies import control_support

_CANCEL = threading.Event()
_SAVE = threading.Event()
_FREEZE = threading.Event()


def _parse_args() -> argparse.Namespace:
    parser = argparse.ArgumentParser(description="MaaS Unsloth job")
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
    if hasattr(signal, "SIGCONT"):
        signal.signal(signal.SIGCONT, signal.SIG_DFL)


def _handle_sigusr2(signum: int, frame: Any) -> None:  # noqa: ARG001
    _FREEZE.clear() if _FREEZE.is_set() else _FREEZE.set()


def _to_text(src: Path, dst: Path) -> int:
    """把 jsonl 转为 SFTTrainer 需要的 ``{"text": ...}`` 行。"""
    count = 0
    with open(src, encoding="utf-8") as inp, open(dst, "w", encoding="utf-8") as out:
        for line in inp:
            line = line.strip()
            if not line:
                continue
            try:
                row = json.loads(line)
            except json.JSONDecodeError:
                row = {"text": line}
            if not isinstance(row, dict):
                continue
            text = str(row.get("text") or row.get("content") or "").strip()
            if not text and row.get("instruction") is not None:
                parts = [str(row.get("instruction") or ""), str(row.get("input") or ""),
                         str(row.get("output") or "")]
                text = "\n".join(p for p in parts if p).strip()
            if not text and isinstance(row.get("conversations"), list):
                text = "\n".join(str(m.get("content") or "") for m in row["conversations"]
                                 if isinstance(m, dict)).strip()
            if text:
                out.write(json.dumps({"text": text}, ensure_ascii=False) + "\n")
                count += 1
    return count


def main() -> int:
    signal.signal(signal.SIGTERM, _handle_sigterm)
    signal.signal(signal.SIGINT, _handle_sigterm)
    if hasattr(signal, "SIGUSR1"):
        signal.signal(signal.SIGUSR1, lambda *_: _SAVE.set())
    if hasattr(signal, "SIGUSR2"):
        signal.signal(signal.SIGUSR2, _handle_sigusr2)

    logging.basicConfig(level=logging.INFO)
    args = _parse_args()
    emitter = JobEmitter()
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
    work = Path(settings.train_work_dir) / f"unsloth-{os.getpid()}"
    model_dir, data_dir, out_dir = work / "model", work / "data", work / "output"
    data_dir.mkdir(parents=True, exist_ok=True)
    out_dir.mkdir(parents=True, exist_ok=True)

    try:
        emitter.progress("model", 5)
        m_bucket, m_prefix = MinioStorage.parse_uri(args.model_uri)
        storage.download_prefix(m_bucket, m_prefix, model_dir)
        emitter.log("INFO", f"基模下载完成 dir={model_dir}")

        emitter.progress("prepare-data", 12)
        d_bucket, d_key = MinioStorage.parse_uri(args.dataset_uri)
        raw_file = download_dataset(storage, d_bucket, d_key, data_dir)
        text_file = data_dir / "train.jsonl"
        samples = _to_text(raw_file, text_file)
        if samples <= 0:
            emitter.error("数据集为空或无可训练文本")
            return 1
        emitter.log("INFO", f"数据集就绪 samples={samples}")

        o_bucket, o_prefix = MinioStorage.parse_uri(args.output_uri)
        storage.ensure_bucket(o_bucket)
        resume_dir = None
        if args.resume_from:
            resume_dir = resolve_resume(storage, o_bucket, o_prefix, args.resume_from,
                                        work / "resume")
            if resume_dir is None:
                emitter.log("WARN", f"[CTL] 检查点恢复失败，回退从头训练: {args.resume_from}")
            else:
                emitter.log("INFO", f"[CTL] 从检查点恢复: {resume_dir}")

        from datasets import load_dataset  # noqa: PLC0415
        from transformers import TrainingArguments  # noqa: PLC0415
        from trl import SFTTrainer  # noqa: PLC0415
        from unsloth import FastLanguageModel  # noqa: PLC0415

        max_seq = int(hyper.get("maxSeqLen", hyper.get("max_seq_len", 2048)) or 2048)
        lr = float(hyper.get("lr", hyper.get("learningRate", 2e-4)) or 2e-4)
        batch = int(hyper.get("perDeviceBatchSize", hyper.get("per_device_batch_size", 2)) or 2)
        accum = int(hyper.get("gradAccumSteps", hyper.get("grad_accum_steps", 4)) or 4)
        epochs = float(hyper.get("epochs", 3) or 3)
        lora_r = int(hyper.get("lora_r", hyper.get("loraR", 16)) or 16)
        lora_alpha = int(hyper.get("lora_alpha", 16) or 16)
        lora_dropout = float(hyper.get("lora_dropout", 0.0) or 0.0)
        targets = hyper.get("target_modules") or ["q_proj", "k_proj", "v_proj", "o_proj"]
        if isinstance(targets, str):
            targets = [t.strip() for t in targets.split(",") if t.strip()]
        ckpt = CheckpointConfig.from_spec(hyper.get("checkpoint"))

        model, tokenizer = FastLanguageModel.from_pretrained(
            model_name=str(model_dir), max_seq_length=max_seq, dtype=None,
            load_in_4bit=(str(args.method).lower() == "qlora"))
        model = FastLanguageModel.get_peft_model(
            model, r=lora_r, lora_alpha=lora_alpha, lora_dropout=lora_dropout,
            target_modules=list(targets), use_gradient_checkpointing="unsloth",
            random_state=3407)

        dataset = load_dataset("json", data_files=str(text_file), split="train")
        if settings.train_max_samples > 0:
            dataset = dataset.select(range(min(settings.train_max_samples, len(dataset))))

        save_strategy = ("steps" if ckpt.every_steps > 0
                         else "epoch" if ckpt.every_epochs > 0 else "no")
        train_args = TrainingArguments(
            output_dir=str(out_dir),
            per_device_train_batch_size=max(1, batch),
            gradient_accumulation_steps=max(1, accum),
            num_train_epochs=max(0.1, epochs),
            learning_rate=lr,
            logging_steps=1,
            save_strategy=save_strategy,
            save_steps=(ckpt.every_steps if ckpt.every_steps > 0 else 500),
            save_total_limit=ckpt.keep,
            bf16=True,
            report_to="none",
            overwrite_output_dir=resume_dir is None,
        )
        ctx = SimpleNamespace(
            config=SimpleNamespace(device="cuda"), checkpoint=ckpt, storage=storage,
            bucket=o_bucket, base_prefix=o_prefix, main_process=True, work=work,
            cancel=_CANCEL, save_event=_SAVE, freeze_event=_FREEZE,
            control_file=os.environ.get("MAAS_TRAIN_CONTROL_FILE", "/tmp/maas-train/control.json"),
            hp_override_file=os.environ.get("MAAS_TRAIN_HP_OVERRIDE_FILE",
                                            "/tmp/maas-train/hp_override.json"),
            save_exit_file=os.environ.get("MAAS_SAVE_EXIT_FILE", "/tmp/maas-train/.save_and_exit"),
            log=lambda msg: emitter.log("INFO", msg),
        )

        def checkpoint_report(**meta: Any) -> None:
            keys = ("step", "epoch", "uri", "sizeBytes", "fileCount", "checksum", "device", "manifest")
            metrics = {k: meta.get(k) for k in keys if meta.get(k) is not None}
            emitter.progress("checkpoint", 0, step=meta.get("step"), total_steps=None, metrics=metrics)

        ctx.checkpoint_report = checkpoint_report
        holder: dict[str, Any] = {}
        reporter = MetricsReporter.from_emitter(emitter, base=20, span=68)
        trainer = SFTTrainer(
            model=model, tokenizer=tokenizer, train_dataset=dataset,
            dataset_text_field="text", max_seq_length=max_seq, args=train_args)
        trainer.add_callback(control_support.build_hf_control_callback(
            ctx, holder, log=lambda msg: emitter.log("INFO", msg),
            report_metrics=reporter.report))
        holder["trainer"] = trainer
        emitter.progress("train", 20)
        trainer.train(resume_from_checkpoint=str(resume_dir) if resume_dir else None)
        reporter.flush()
        emitter.progress("save", 88)

        model.save_pretrained(str(out_dir / "adapter"))
        tokenizer.save_pretrained(str(out_dir / "adapter"))
        emitter.progress("upload", 90)
        count = 0
        for file in sorted(p for p in out_dir.rglob("*") if p.is_file()):
            rel = file.relative_to(out_dir).as_posix()
            if any(part.startswith("checkpoint-") for part in Path(rel).parts):
                continue
            if rel == "adapter" or rel.startswith("adapter/"):
                storage.upload(o_bucket, f"{o_prefix.rstrip('/')}/{rel}", file)
                count += 1
        emitter.progress("cleanup", 99)
        emitter.result("succeeded", output_uri=args.output_uri,
                       metrics={"mode": "cuda-gpu", "precision": "bf16", "files": count,
                                "trainRuntime": "unsloth", "samples": samples})
        return 0
    except Exception as ex:  # noqa: BLE001
        if _CANCEL.is_set():
            emitter.result("cancelled")
            return 0
        emitter.error(str(ex))
        return 1


if __name__ == "__main__":
    sys.exit(main())
