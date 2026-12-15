# AI-MaaS - AI Model as a Service Platform
# Copyright (c) 2026 清如许 <solomonxu@163.com>
# SPDX-License-Identifier: Apache-2.0

"""视频分类/动作识别策略（VideoMAE + LoRA）。

- 基模：transformers `AutoModelForVideoClassification`（VideoMAE 系）；
- 解码：PyAV 直接解码视频文件，按均匀采样取 `num_frames` 帧（RGB）；
- LoRA：注意力 `query/value`（不匹配回退 all-linear）+ 分类头重设；
- 指标：accuracy/macro-F1；产物：adapter + label_map.json + train_meta.json。
"""

from __future__ import annotations

import json
import logging
from pathlib import Path
from typing import Any

from model_trainer.metrics.report import MetricsReporter
from model_trainer.training.strategies import control_support
from model_trainer.config.registry import STRATEGY, register
from model_trainer.training.contracts import TrainContext
from model_trainer.training.strategies.hf_peft import HfPeftStrategy
from model_trainer.training.strategies.tabular_train import classification_metrics
from model_trainer.training.types import TrainArtifact

logger = logging.getLogger(__name__)

_hfp = HfPeftStrategy()
_LORA_TARGETS = ("query", "value")


def decode_frames(path: str, num_frames: int) -> list[Any]:
    """均匀采样解码视频为 RGB PIL 帧列表（PyAV）。"""
    import av  # noqa: PLC0415
    from PIL import Image  # noqa: PLC0415

    frames: list[Any] = []
    with av.open(path) as container:
        stream = container.streams.video[0]
        total = int(stream.frames) or 0
        if total > 0:
            idxs = {round(i * (total - 1) / max(1, num_frames - 1)) for i in range(num_frames)}
            want = sorted(idxs)
            for i, frame in enumerate(container.decode(stream)):
                if i in want:
                    frames.append(Image.fromarray(frame.to_ndarray(format="rgb24")))
                if len(frames) >= num_frames:
                    break
        else:
            collected = [Image.fromarray(f.to_ndarray(format="rgb24")) for f in container.decode(stream)]
            if collected:
                step = max(1, len(collected) // num_frames)
                frames = collected[::step][:num_frames]
    if not frames:
        raise ValueError(f"视频解码为空: {path}")
    while len(frames) < num_frames:      # 不足则重复末帧
        frames.append(frames[-1])
    return frames[:num_frames]


class _VideoDataset:
    """视频分类数据集（返回 pixel_values [T,C,H,W] 与 label）。"""

    def __init__(self, records: list[dict[str, Any]], label_map: dict[str, int],
                 processor: Any, num_frames: int) -> None:
        self._records = records
        self._label_map = label_map
        self._processor = processor
        self._num_frames = num_frames

    def __len__(self) -> int:
        return len(self._records)

    def __getitem__(self, idx: int) -> dict[str, Any]:
        rec = self._records[idx]
        frames = decode_frames(rec["video_path"], self._num_frames)
        pixel = self._processor(images=frames, return_tensors="pt")["pixel_values"][0]
        return {"pixel_values": pixel, "labels": self._label_map[rec["label"]]}


@register(STRATEGY, "video-class")
class VideoClassStrategy:
    """视频分类（name="video-class"）。"""

    name = "video-class"

    def train(self, ctx: TrainContext) -> TrainArtifact:
        import torch  # noqa: PLC0415
        from peft import LoraConfig, get_peft_model  # noqa: PLC0415
        from transformers import (  # noqa: PLC0415
            AutoImageProcessor,
            AutoModelForVideoClassification,
            Trainer,
            TrainingArguments,
        )

        _hfp._report(ctx, "prepare-data", 2)
        hyper = dict(getattr(ctx.spec, "hyperparams", None) or {})
        num_frames = int(hyper.get("num_frames", 16) or 16)
        records = ctx.records
        labels = sorted({r["label"] for r in records})
        label_map = {name: i for i, name in enumerate(labels)}
        ctx.log(f"[VIDEO] start samples={len(records)} classes={len(labels)} "
                f"frames={num_frames} model={ctx.base_src}")

        processor = AutoImageProcessor.from_pretrained(ctx.base_src)
        model = AutoModelForVideoClassification.from_pretrained(ctx.base_src, trust_remote_code=True)
        cfg_frames = int(getattr(model.config, "num_frames", 0) or 0)   # 帧数须与基模一致
        if cfg_frames > 0 and cfg_frames != num_frames:
            ctx.log(f"[VIDEO] num_frames {num_frames} -> {cfg_frames}（对齐基模 config）")
            num_frames = cfg_frames
        model.config.num_labels = len(labels)
        if hasattr(model, "num_labels"):
            model.num_labels = len(labels)
        self._resize_head(model, len(labels))
        lora = ctx.config.lora
        try:
            model = get_peft_model(model, LoraConfig(
                r=lora.r, lora_alpha=lora.alpha, lora_dropout=lora.dropout,
                target_modules=list(_LORA_TARGETS), modules_to_save=["classifier"]))
        except Exception as ex:  # noqa: BLE001 - 目标层不匹配回退 all-linear
            logger.warning("[VIDEO] target=%s 不匹配（%s），回退 all-linear", _LORA_TARGETS, ex)
            model = get_peft_model(model, LoraConfig(
                r=lora.r, lora_alpha=lora.alpha, lora_dropout=lora.dropout,
                target_modules="all-linear", modules_to_save=["classifier"]))
        _hfp._report(ctx, "model", 10)

        val = max(1, int(len(records) * float(hyper.get("val_ratio", 0.2) or 0.2)))
        val_records, train_records = records[:val], records[val:] or records
        args = TrainingArguments(
            output_dir=str(ctx.work / "ckpt"), remove_unused_columns=False,
            per_device_train_batch_size=max(1, ctx.config.per_device_batch_size),
            gradient_accumulation_steps=max(1, ctx.config.grad_accum_steps),
            num_train_epochs=max(1, int(ctx.config.epochs)), learning_rate=float(ctx.config.lr),
            logging_steps=1,
            save_strategy=("steps" if ctx.checkpoint.every_steps > 0
                           else "epoch" if ctx.checkpoint.every_epochs > 0 else "no"),
            save_steps=(ctx.checkpoint.every_steps if ctx.checkpoint.every_steps > 0 else 500),
            save_total_limit=ctx.checkpoint.keep,
            report_to=[])
        holder: dict[str, Any] = {}
        reporter = MetricsReporter(getattr(ctx, "progress", None), base=15, span=70)
        trainer = Trainer(
            model=model, args=args,
            train_dataset=_VideoDataset(train_records, label_map, processor, num_frames),
            eval_dataset=_VideoDataset(val_records, label_map, processor, num_frames),
            compute_metrics=self._compute_metrics,
            callbacks=[control_support.build_hf_control_callback(ctx, holder, report_metrics=reporter.report)])
        holder["trainer"] = trainer
        _hfp._report(ctx, "train", 15)
        resume = str(ctx.resume_dir) if getattr(ctx, "resume_dir", None) else None
        if resume:
            ctx.log(f"从检查点恢复训练：{resume}")
        trainer.train(resume_from_checkpoint=resume)
        _hfp._report(ctx, "save", 85)

        if not ctx.main_process:
            _hfp._report(ctx, "cleanup", 99)
            return TrainArtifact(uri="", checksum="", size_bytes=0, files=[], metrics={})
        metrics = self._eval(trainer)
        artifact = self._save(ctx, model, label_map, num_frames, metrics)
        ctx.log(f"[VIDEO] done samples={len(records)} metrics={metrics}")
        return artifact

    def _resize_head(self, model: Any, num_labels: int) -> None:
        import torch.nn as nn  # noqa: PLC0415

        hidden = getattr(model.config, "hidden_size", None) or getattr(model.config, "embed_dim", None)
        if hasattr(model, "classifier") and hidden:
            old = model.classifier
            if getattr(old, "out_features", None) != num_labels:
                model.classifier = nn.Linear(hidden, num_labels)

    def _compute_metrics(self, pred: Any) -> dict[str, float]:
        import numpy as np  # noqa: PLC0415

        inds = np.argmax(pred.predictions, axis=1)
        return classification_metrics(inds.tolist(), pred.label_ids.tolist())

    def _eval(self, trainer: Any) -> dict[str, float]:
        try:
            out = trainer.evaluate()
            return {k[len("eval_"):]: float(v) for k, v in out.items() if k.startswith("eval_")}
        except Exception as ex:  # noqa: BLE001
            logger.warning("[VIDEO] evaluate failed: %s", ex)
            return {}

    def _save(self, ctx: TrainContext, model: Any, label_map: dict[str, int], num_frames: int,
              metrics: dict[str, float]) -> TrainArtifact:
        out_dir = ctx.work / "adapter"
        out_dir.mkdir(parents=True, exist_ok=True)
        model.save_pretrained(str(out_dir))
        (out_dir / "label_map.json").write_text(json.dumps(label_map, ensure_ascii=False), encoding="utf-8")
        (out_dir / "train_meta.json").write_text(
            json.dumps({"strategy": self.name, "classes": len(label_map), "num_frames": num_frames},
                       ensure_ascii=False), encoding="utf-8")
        files = sorted(p.relative_to(out_dir).as_posix() for p in out_dir.rglob("*") if p.is_file())
        _hfp._report(ctx, "upload", 92)
        artifact = _hfp._upload(ctx, out_dir, files)
        artifact.metrics.update({"modality": "video", "task": "video-classification", **metrics})
        return artifact


register(STRATEGY, "video-class")(VideoClassStrategy())
