# AI-MaaS - AI Model as a Service Platform
# Copyright (c) 2026 清如许 <solomonxu@163.com>
# SPDX-License-Identifier: Apache-2.0

"""视觉分类 LoRA 策略（ViT + PEFT LoRA）。

- 基模：transformers `AutoModelForImageClassification`（ViT 系），替换分类头为数据类别数；
- LoRA：`target_modules=["query","value"]`，并 `modules_to_save=["classifier"]` 训练分类头；
- 预处理：优先基模 `AutoImageProcessor`，缺失回退 ImageNet 常量归一化；
- 产物：LoRA adapter + `label_map.json` + `train_meta.json`；指标 accuracy/macro-F1。
"""

from __future__ import annotations

import json
import logging
from pathlib import Path
from typing import Any

from model_trainer.config.registry import STRATEGY, register
from model_trainer.training.contracts import TrainContext
from model_trainer.metrics.report import MetricsReporter
from model_trainer.training.strategies import control_support
from model_trainer.training.strategies.hf_peft import HfPeftStrategy
from model_trainer.training.strategies.tabular_train import classification_metrics
from model_trainer.training.types import TrainArtifact

logger = logging.getLogger(__name__)

_hfp = HfPeftStrategy()
_IMAGENET_MEAN = (0.485, 0.456, 0.406)
_IMAGENET_STD = (0.229, 0.224, 0.225)


class _ImageDataset:
    """图像分类数据集（返回 pixel_values + labels）。"""

    def __init__(self, records: list[dict[str, Any]], label_map: dict[str, int],
                 processor: Any, size: int) -> None:
        self._records = records
        self._label_map = label_map
        self._processor = processor
        self._size = size

    def __len__(self) -> int:
        return len(self._records)

    def __getitem__(self, idx: int) -> dict[str, Any]:
        import numpy as np  # noqa: PLC0415
        from PIL import Image  # noqa: PLC0415

        rec = self._records[idx]
        image = Image.open(rec["image_path"]).convert("RGB")
        if self._processor is not None:
            # 处理器负责缩放/归一化（保持与基模一致，避免二次缩放损失）
            pixel = self._processor(images=image, return_tensors="np")["pixel_values"][0]
        else:
            arr = np.asarray(image.resize((self._size, self._size)), dtype="float32") / 255.0
            pixel = (arr - np.asarray(_IMAGENET_MEAN, dtype="float32")) / np.asarray(
                _IMAGENET_STD, dtype="float32")
            pixel = pixel.transpose(2, 0, 1)
        return {"pixel_values": pixel.astype("float32"),
                "labels": self._label_map[rec["label"]]}


@register(STRATEGY, "vit-lora")
class VitLoraStrategy:
    """ViT 图像分类 LoRA（name="vit-lora"）。"""

    name = "vit-lora"

    def train(self, ctx: TrainContext) -> TrainArtifact:
        import torch  # noqa: PLC0415
        from peft import LoraConfig, get_peft_model  # noqa: PLC0415
        from transformers import (  # noqa: PLC0415
            AutoImageProcessor,
            AutoModelForImageClassification,
            Trainer,
            TrainingArguments,
        )

        _hfp._report(ctx, "prepare-data", 2)
        records = ctx.records
        labels = sorted({r["label"] for r in records})
        label_map = {name: i for i, name in enumerate(labels)}
        size = int(getattr(ctx.config, "image_size", 0) or 0) or 224
        ctx.log(f"[VIT] start samples={len(records)} classes={len(labels)} model={ctx.base_src}")

        processor = self._load_processor(AutoImageProcessor, ctx.base_src)
        model = AutoModelForImageClassification.from_pretrained(ctx.base_src, trust_remote_code=True)
        model.config.num_labels = len(labels)
        model.config.id2label = {i: n for n, i in label_map.items()}
        model.config.label2id = label_map
        if hasattr(model, "num_labels"):      # HF 损失按属性 num_labels 计算，必须同步
            model.num_labels = len(labels)
        self._resize_head(model, len(labels))
        lora = ctx.config.lora
        peft_config = LoraConfig(r=lora.r, lora_alpha=lora.alpha, lora_dropout=lora.dropout,
                                 target_modules=["query", "value"], modules_to_save=["classifier"])
        model = get_peft_model(model, peft_config)
        _hfp._report(ctx, "model", 10)

        val = max(1, int(len(records) * float(self._val_ratio(ctx))))
        val_records, train_records = records[:val], records[val:] or records
        args = TrainingArguments(
            output_dir=str(ctx.work / "ckpt"), remove_unused_columns=False,
            per_device_train_batch_size=max(1, ctx.config.per_device_batch_size),
            gradient_accumulation_steps=max(1, ctx.config.grad_accum_steps),
            num_train_epochs=max(1, int(ctx.config.epochs)), learning_rate=float(ctx.config.lr),
            logging_steps=5,
            save_strategy=("steps" if ctx.checkpoint.every_steps > 0
                           else "epoch" if ctx.checkpoint.every_epochs > 0 else "no"),
            save_steps=(ctx.checkpoint.every_steps if ctx.checkpoint.every_steps > 0 else 500),
            save_total_limit=ctx.checkpoint.keep,
            report_to=[])
        holder: dict[str, Any] = {}
        reporter = MetricsReporter(getattr(ctx, "progress", None), base=15, span=70)
        trainer = Trainer(
            model=model, args=args,
            train_dataset=_ImageDataset(train_records, label_map, processor, size),
            eval_dataset=_ImageDataset(val_records, label_map, processor, size),
            compute_metrics=lambda p: self._metrics(p))
        trainer.add_callback(control_support.build_hf_control_callback(ctx, holder, report_metrics=reporter.report))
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
        artifact = self._save(ctx, model, label_map, metrics)
        ctx.log(f"[VIT] done samples={len(records)} metrics={metrics}")
        return artifact

    def _load_processor(self, AutoImageProcessor: Any, base_src: str) -> Any:
        try:
            return AutoImageProcessor.from_pretrained(base_src)
        except Exception as ex:  # noqa: BLE001 - 缺 preprocessor_config 时回退常量
            logger.warning("[VIT] image processor 缺失，回退 ImageNet 归一化：%s", ex)
            return None

    def _resize_head(self, model: Any, num_labels: int) -> None:
        """替换分类头以匹配数据类别数（ViT: classifier；其他: 常见命名）。"""
        import torch.nn as nn  # noqa: PLC0415

        hidden = getattr(model.config, "hidden_size", None)
        head_name = "classifier" if hasattr(model, "classifier") else None
        if head_name is None or hidden is None:
            return
        old = getattr(model, head_name)
        if getattr(old, "out_features", None) != num_labels:
            setattr(model, head_name, nn.Linear(hidden, num_labels))

    def _val_ratio(self, ctx: TrainContext) -> float:
        hyper = getattr(ctx.spec, "hyperparams", None) or {}
        return float(hyper.get("val_ratio", 0.2) or 0.2)

    def _metrics(self, pred: Any) -> dict[str, float]:
        import numpy as np  # noqa: PLC0415

        inds = np.argmax(pred.predictions, axis=1)
        return classification_metrics(inds.tolist(), pred.label_ids.tolist())

    def _eval(self, trainer: Any) -> dict[str, float]:
        try:
            out = trainer.evaluate()
            return {k[len("eval_"):]: float(v) for k, v in out.items() if k.startswith("eval_")}
        except Exception as ex:  # noqa: BLE001 - 评估失败不阻断产物
            logger.warning("[VIT] evaluate failed: %s", ex)
            return {}

    def _save(self, ctx: TrainContext, model: Any, label_map: dict[str, int],
              metrics: dict[str, float]) -> TrainArtifact:
        out_dir = ctx.work / "adapter"
        out_dir.mkdir(parents=True, exist_ok=True)
        model.save_pretrained(str(out_dir))
        (out_dir / "label_map.json").write_text(json.dumps(label_map, ensure_ascii=False), encoding="utf-8")
        (out_dir / "train_meta.json").write_text(
            json.dumps({"strategy": self.name, "classes": len(label_map)}, ensure_ascii=False),
            encoding="utf-8")
        files = sorted(p.relative_to(out_dir).as_posix() for p in out_dir.rglob("*") if p.is_file())
        _hfp._report(ctx, "upload", 92)
        artifact = _hfp._upload(ctx, out_dir, files)
        artifact.metrics.update({"modality": "image", "task": "image-classification", **metrics})
        return artifact


register(STRATEGY, "vit-lora")(VitLoraStrategy())
