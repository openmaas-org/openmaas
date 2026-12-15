# AI-MaaS - AI Model as a Service Platform
# Copyright (c) 2026 清如许 <solomonxu@163.com>
# SPDX-License-Identifier: Apache-2.0

"""视觉语言（VLM / LLaVA 式）LoRA 训练策略。

依赖（视觉栈）：torch/transformers/peft/datasets/Pillow。
复用 HfPeftStrategy 的进度/状态/上传逻辑。

说明：CPU 仅适合极小 VLM（如 SmolVLM-256M）小样本冒烟；常规 7B VLM 需 GPU。
"""

from __future__ import annotations

import logging
from pathlib import Path
from typing import Any

from model_trainer.config.registry import STRATEGY, register
from model_trainer.training.contracts import TrainContext
from model_trainer.training.strategies.hf_peft import HfPeftStrategy
from model_trainer.training.types import TrainArtifact

logger = logging.getLogger(__name__)

_hfp = HfPeftStrategy()


def _longest_edge(value: Any) -> int | None:
    """从处理器尺寸配置（dict/int）取最长边。"""
    if isinstance(value, dict):
        for k in ("longest_edge", "max_edge", "height", "width"):
            v = value.get(k)
            if isinstance(v, int):
                return v
    if isinstance(value, int):
        return value
    return None


def _adapt_image_size(processor: Any) -> dict[str, Any] | None:
    """自适应尺寸：若 `size` 最长边超过 `max_image_size`，收敛到上限。

    @return 调整描述 {param, from, to}；无需调整返回 None（供**上报/日志**，不静默）。
    """
    img_proc = getattr(processor, "image_processor", None)
    if img_proc is None:
        return None
    size = getattr(img_proc, "size", None)
    max_size = getattr(img_proc, "max_image_size", None)
    s, m = _longest_edge(size), _longest_edge(max_size)
    if s is None or m is None or s <= m:
        return None
    try:
        if isinstance(size, dict):
            size["longest_edge"] = m
            img_proc.size = size
        else:
            img_proc.size = {"longest_edge": m}
    except Exception:  # noqa: BLE001 - 属性只读时忽略
        return None
    return {"param": "image.size.longest_edge", "from": s, "to": m}


def _text_of(record: dict[str, Any], processor: Any) -> str:
    """记录 → 训练文本（messages 走 chat 模板；否则用 text）。"""
    messages = record.get("messages")
    if messages:
        try:
            return processor.apply_chat_template(messages, add_generation_prompt=False, tokenize=False)
        except Exception:  # noqa: BLE001 - 无 chat 模板时降级拼接
            return "\n".join(str(m.get("value", "")) for m in messages if isinstance(m, dict))
    return record.get("text", "")


class VlmLoraStrategy:
    """VLM 参数高效微调（name="vlm-lora"）。"""

    name = "vlm-lora"

    def train(self, ctx: TrainContext) -> TrainArtifact:
        import torch  # noqa: PLC0415
        from datasets import Dataset  # noqa: PLC0415
        from peft import LoraConfig, get_peft_model  # noqa: PLC0415
        from PIL import Image  # noqa: PLC0415
        from transformers import (  # noqa: PLC0415
            AutoModelForVision2Seq,
            AutoProcessor,
            Trainer,
            TrainingArguments,
        )

        _hfp._report(ctx, "model", 5)
        processor = AutoProcessor.from_pretrained(ctx.base_src)
        adj = _adapt_image_size(processor)
        if adj is not None:
            # 自适应调整必须可见（日志事件上报），不静默
            ctx.log(f"[VLM ADAPT] {adj['param']} {adj['from']} -> {adj['to']}（对齐 max_image_size）")
        dtype = torch.float32 if ctx.config.device == "cpu" else torch.bfloat16
        model = AutoModelForVision2Seq.from_pretrained(ctx.base_src, torch_dtype=dtype)
        lora = ctx.config.lora
        peft_config = LoraConfig(r=lora.r, lora_alpha=lora.alpha, lora_dropout=lora.dropout,
                                 target_modules=["q_proj", "v_proj"], bias="none")
        model = get_peft_model(model, peft_config)
        model.to(ctx.config.device)
        _hfp._report(ctx, "lora", 8)

        image_paths = [r.get("image_path") or "" for r in ctx.records]
        texts = [_text_of(r, processor) for r in ctx.records]
        dataset = Dataset.from_dict({"image_path": image_paths, "text": texts})
        _hfp._report(ctx, "tokenize", 10)
        ctx.log(f"VLM 样本准备完成 samples={len(texts)}")

        pad_id = getattr(processor.tokenizer, "pad_token_id", None)
        # Idefics3/SmolVLM 处理器要求“每样本图像列表”（[[img],...]）；Llava 等要求扁平列表
        pname = type(processor).__name__
        nested_images = "SmolVLM" in pname or "Idefics" in pname

        class _Collator:
            def __call__(self, batch: list[dict[str, Any]]) -> dict[str, Any]:
                imgs = [Image.open(b["image_path"]).convert("RGB") if b["image_path"] else None
                        for b in batch]
                texts = [b["text"] for b in batch]
                if nested_images:
                    # Idefics3/SmolVLM：文本需含 <image> 占位（每图一个）
                    texts = [("<image>\n" + t) if img is not None else t for t, img in zip(texts, imgs)]
                    images: Any = [[i] for i in imgs]
                else:
                    images = imgs
                enc = processor(images=images, text=texts, return_tensors="pt", padding=True)
                labels = enc["input_ids"].clone()
                if pad_id is not None:
                    labels[labels == pad_id] = -100
                enc["labels"] = labels
                return enc

        def _collate(features: list[dict[str, Any]]) -> dict[str, Any]:
            return _Collator()(features)

        args = TrainingArguments(
            output_dir=str(ctx.work / "ckpt"),
            per_device_train_batch_size=ctx.config.per_device_batch_size,
            gradient_accumulation_steps=ctx.config.grad_accum_steps,
            num_train_epochs=ctx.config.epochs,
            learning_rate=ctx.config.lr,
            logging_steps=1,
            save_strategy=("steps" if ctx.checkpoint.every_steps > 0
                           else "epoch" if ctx.checkpoint.every_epochs > 0 else "no"),
            save_steps=(ctx.checkpoint.every_steps if ctx.checkpoint.every_steps > 0 else 500),
            save_total_limit=ctx.checkpoint.keep,
            report_to=[],
            remove_unused_columns=False,
            use_cpu=ctx.config.device == "cpu",
        )
        holder: dict[str, Any] = {}
        trainer = Trainer(model=model, args=args, train_dataset=dataset,
                          data_collator=_collate,
                          callbacks=[_hfp._build_callback(ctx, holder)])
        holder["trainer"] = trainer
        resume = str(ctx.resume_dir) if getattr(ctx, "resume_dir", None) else None
        if resume:
            ctx.log(f"从检查点恢复训练：{resume}")
        result = trainer.train(resume_from_checkpoint=resume)
        _hfp._report(ctx, "save", 82)
        ctx.log("VLM 训练结束，保存适配器…")

        if not ctx.main_process:
            _hfp._report(ctx, "cleanup", 99)
            return TrainArtifact(uri="", checksum="", size_bytes=0, files=[],
                                 metrics=getattr(result, "metrics", {}) or {})

        adapter_dir = ctx.work / "adapter"
        model.save_pretrained(str(adapter_dir))
        _hfp._write_state(ctx, trainer, result)
        files = sorted(p.name for p in adapter_dir.iterdir() if p.is_file())
        files = files + ["trainer_state.json", "training_metrics.jsonl"]
        _hfp._report(ctx, "upload", 92)
        artifact = _hfp._upload(ctx, adapter_dir, files)
        metrics = dict(artifact.metrics)
        metrics["modality"] = "multimodal"
        artifact.metrics = metrics
        _hfp._report(ctx, "cleanup", 99)
        return artifact


register(STRATEGY, "vlm-lora")(VlmLoraStrategy())
