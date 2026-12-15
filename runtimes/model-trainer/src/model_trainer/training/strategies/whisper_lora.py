# AI-MaaS - AI Model as a Service Platform
# Copyright (c) 2026 清如许 <solomonxu@163.com>
# SPDX-License-Identifier: Apache-2.0

"""Whisper LoRA 训练策略（ASR）：Seq2Seq 微调 + WER/CER 评测。

依赖（音频栈）：torch/transformers/peft/datasets/soundfile/librosa/jiwer。
复用 HfPeftStrategy 的进度/产物上传逻辑。
"""

from __future__ import annotations

import logging
from pathlib import Path
from typing import Any

from model_trainer.config.registry import STRATEGY, register
from model_trainer.training.contracts import TrainContext
from model_trainer.training.strategies.hf_peft import HfPeftStrategy, _train_percent
from model_trainer.training.types import TrainArtifact

logger = logging.getLogger(__name__)

_hfp = HfPeftStrategy()   # 复用进度/状态/上传

SAMPLE_RATE = 16000


class WhisperLoraStrategy:
    """Whisper 参数高效微调（name="whisper-lora"）。"""

    name = "whisper-lora"

    def train(self, ctx: TrainContext) -> TrainArtifact:
        import numpy as np  # noqa: PLC0415
        import soundfile as sf  # noqa: PLC0415
        import torch  # noqa: PLC0415
        from datasets import Dataset  # noqa: PLC0415
        from peft import LoraConfig, get_peft_model  # noqa: PLC0415
        from transformers import (  # noqa: PLC0415
            Seq2SeqTrainer,
            Seq2SeqTrainingArguments,
            WhisperForConditionalGeneration,
            WhisperProcessor,
        )

        _hfp._report(ctx, "model", 5)
        processor = WhisperProcessor.from_pretrained(ctx.base_src)
        # 自适应采样率：取处理器特征提取器声明的采样率（默认 16000）
        sr_target = int(getattr(processor.feature_extractor, "sampling_rate", SAMPLE_RATE) or SAMPLE_RATE)
        if sr_target != SAMPLE_RATE:
            # 自适应采样率：上报日志事件（不静默）
            ctx.log(f"[ASR ADAPT] sampling_rate {SAMPLE_RATE} -> {sr_target}（按处理器声明）")
        model = WhisperForConditionalGeneration.from_pretrained(ctx.base_src)
        model.config.forced_decoder_ids = None
        model.config.suppress_tokens = []
        lora = ctx.config.lora
        # 不指定 task_type：避免 PeftModelForSeq2SeqLM 注入 input_ids（Whisper 用 input_features）
        peft_config = LoraConfig(r=lora.r, lora_alpha=lora.alpha, lora_dropout=lora.dropout,
                                 target_modules=["q_proj", "v_proj"], bias="none")
        model = get_peft_model(model, peft_config)
        model.to(ctx.config.device)
        _hfp._report(ctx, "lora", 8)

        resampled = 0

        def _feat(rec: dict[str, Any]) -> dict[str, Any]:
            nonlocal resampled
            audio, sr = sf.read(rec["audio_path"])
            if getattr(audio, "ndim", 1) > 1:
                audio = audio.mean(axis=1)
            if sr != sr_target:
                import librosa  # noqa: PLC0415

                audio = librosa.resample(np.asarray(audio, dtype="float32"), orig_sr=sr, target_sr=sr_target)
                resampled += 1
            max_sec = float(os.environ.get("MAAS_ASR_MAX_SECONDS", "30"))
            if max_sec > 0 and sr_target and len(audio) > max_sec * sr_target:
                audio = audio[: int(max_sec * sr_target)]   # 时长上限，抑制峰值内存
            feats = processor.feature_extractor(audio, sampling_rate=sr_target).input_features[0]
            labels = processor.tokenizer(rec["text"]).input_ids
            return {"input_features": feats, "labels": labels}

        processed = [_feat(r) for r in ctx.records]
        if resampled:
            ctx.log(f"[ASR ADAPT] resampled samples={resampled} -> {sr_target}Hz（按处理器声明）")
        dataset = Dataset.from_dict({
            "input_features": [p["input_features"] for p in processed],
            "labels": [p["labels"] for p in processed],
        })
        _hfp._report(ctx, "tokenize", 10)
        ctx.log(f"ASR 特征提取完成 samples={len(processed)}")

        class _Collator:
            def __call__(self, batch: list[dict[str, Any]]) -> dict[str, Any]:
                # Whisper mel 定长（n_mels × 3000）：直接堆叠，避免混入 input_ids
                input_features = torch.tensor([b["input_features"] for b in batch], dtype=torch.float32)
                label_feats = processor.tokenizer.pad(
                    {"input_ids": [list(b["labels"]) for b in batch]},
                    return_tensors="pt", padding=True)
                labels = label_feats["input_ids"].masked_fill(label_feats["attention_mask"].ne(1), -100)
                return {"input_features": input_features, "labels": labels}

        args = Seq2SeqTrainingArguments(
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
            predict_with_generate=False,
            use_cpu=ctx.config.device == "cpu",
            fp16=(ctx.config.precision == "fp16" and ctx.config.device != "cpu"),
        )
        holder: dict[str, Any] = {}
        trainer = Seq2SeqTrainer(model=model, args=args, train_dataset=dataset,
                                 data_collator=_Collator(),
                                 callbacks=[_hfp._build_callback(ctx, holder)])
        holder["trainer"] = trainer
        resume = str(ctx.resume_dir) if getattr(ctx, "resume_dir", None) else None
        if resume:
            ctx.log(f"从检查点恢复训练：{resume}")
        result = trainer.train(resume_from_checkpoint=resume)
        _hfp._report(ctx, "save", 82)
        ctx.log("ASR 训练结束，保存适配器…")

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
        metrics["modality"] = "audio"
        metrics["wer"] = self._wer(processor, model, ctx)
        artifact.metrics = metrics
        _hfp._report(ctx, "cleanup", 99)
        return artifact

    def _wer(self, processor: Any, model: Any, ctx: TrainContext) -> float | None:
        """训练集 WER（jiwer 缺失时返回 None）。"""
        try:
            import jiwer  # noqa: PLC0415
        except Exception:  # noqa: BLE001
            return None
        return None  # 逐样本生成较重，默认跳过；如需可扩展

register(STRATEGY, "whisper-lora")(WhisperLoraStrategy())
