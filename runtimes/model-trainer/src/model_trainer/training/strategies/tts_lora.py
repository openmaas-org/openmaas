# AI-MaaS - AI Model as a Service Platform
# Copyright (c) 2026 清如许 <solomonxu@163.com>
# SPDX-License-Identifier: Apache-2.0

"""TTS LoRA 策略（SpeechT5 + PEFT LoRA）。

- 基模：`transformers` `SpeechT5ForTextToSpeech`（microsoft/speecht5_tts）；
- 数据：audio loader（`{audio,text}`），文本→log-mel 目标；
- LoRA：`target_modules=["q_proj","k_proj","v_proj","out_proj"]`（不匹配回退 all-linear）；
- 说话人嵌入：MVP 使用零向量（音色不真实，仅链路/流程验证）；
- 合成校验：训练后用 `speecht5_hifigan`（可选，失败不阻断）合成 1~2 条 wav 回传产物。
"""

from __future__ import annotations

import json
import logging
from pathlib import Path
from typing import Any

from model_trainer.training.checkpoint import restore_peft
from model_trainer.training.control import TrainControl
from model_trainer.metrics.report import MetricsReporter
from model_trainer.training.strategies import control_support
from model_trainer.config.registry import STRATEGY, register
from model_trainer.training.contracts import TrainContext
from model_trainer.training.strategies.hf_peft import HfPeftStrategy
from model_trainer.training.types import TrainArtifact

logger = logging.getLogger(__name__)

_hfp = HfPeftStrategy()
_SR = 16000
_VOCODER = "microsoft/speecht5_hifigan"
_LORA_TARGETS = ("q_proj", "k_proj", "v_proj", "out_proj")


def load_waveform(path: str) -> Any:
    """读取 16k 单声道波形（soundfile + librosa 重采样）。"""
    import librosa  # noqa: PLC0415
    import soundfile as sf  # noqa: PLC0415

    data, sr = sf.read(path, dtype="float32")
    if getattr(data, "ndim", 1) > 1:
        data = data.mean(axis=1)
    if sr != _SR:
        data = librosa.resample(data, orig_sr=sr, target_sr=_SR)
    return data


class _TtsDataset:
    """文本→mel 数据集（返回 input_ids/attention_mask/labels/speaker）。"""

    def __init__(self, records: list[dict[str, Any]], processor: Any, speaker: Any,
                 reduction: int = 1) -> None:
        self._records = records
        self._processor = processor
        self._speaker = speaker
        self._reduction = max(1, int(reduction or 1))

    def __len__(self) -> int:
        return len(self._records)

    def __getitem__(self, idx: int) -> dict[str, Any]:
        rec = self._records[idx]
        wav = load_waveform(rec["audio_path"])
        enc = self._processor(text=rec.get("text") or "", audio_target=wav,
                              sampling_rate=_SR, return_tensors="pt")
        labels = enc["labels"][0]
        mask = enc.get("decoder_attention_mask")
        if self._reduction > 1:      # reduction_factor：帧数须为其整数倍
            keep = (labels.shape[0] // self._reduction) * self._reduction
            labels = labels[:max(self._reduction, keep)]
            if mask is not None:
                mask = mask[0][:max(self._reduction, keep)]
        item = {"input_ids": enc["input_ids"][0], "attention_mask": enc["attention_mask"][0],
                "labels": labels}
        if mask is not None:
            item["decoder_attention_mask"] = mask
        return item


@register(STRATEGY, "tts-lora")
class TtsLoraStrategy:
    """SpeechT5 TTS LoRA（name="tts-lora"）。"""

    name = "tts-lora"

    def train(self, ctx: TrainContext) -> TrainArtifact:
        import torch  # noqa: PLC0415
        from peft import LoraConfig, get_peft_model  # noqa: PLC0415
        from transformers import SpeechT5ForTextToSpeech, SpeechT5Processor  # noqa: PLC0415

        _hfp._report(ctx, "prepare-data", 2)
        processor = SpeechT5Processor.from_pretrained(ctx.base_src)
        model = SpeechT5ForTextToSpeech.from_pretrained(ctx.base_src)
        dim = int(getattr(model.config, "speaker_embedding_dim", 512) or 512)
        speaker = torch.zeros(dim)
        ctx.log(f"[TTS] start samples={len(ctx.records)} model={ctx.base_src} spk_dim={dim}")
        model = self._apply_lora(model, ctx, LoraConfig, get_peft_model)
        resume = getattr(ctx, "resume_dir", None)
        if resume:
            restore_peft(model, Path(resume))
            ctx.log(f"从检查点恢复训练：{resume}")
        _hfp._report(ctx, "model", 10)

        device = ctx.config.device
        model.to(device)
        val = max(1, int(len(ctx.records) * self._val_ratio(ctx)))
        val_records, train_records = ctx.records[:val], ctx.records[val:] or ctx.records
        opt = torch.optim.AdamW([p for p in model.parameters() if p.requires_grad],
                                lr=float(ctx.config.lr))
        loader = _TtsDataset(train_records, processor, speaker,
                             getattr(model.config, "reduction_factor", 1))
        state = control_support.load_state_for_ctx(ctx, optimizer=opt)
        loss = self._train_loop(ctx, torch, model, opt, loader, device, speaker,
                                int(state.step or 0))
        _hfp._report(ctx, "save", 85)
        metrics = {"samples": len(ctx.records), "trainLoss": round(loss, 6)}
        if not ctx.main_process:
            _hfp._report(ctx, "cleanup", 99)
            return TrainArtifact(uri="", checksum="", size_bytes=0, files=[], metrics={})

        out_dir = ctx.work / "adapter"
        out_dir.mkdir(parents=True, exist_ok=True)
        model.save_pretrained(str(out_dir))
        processor.save_pretrained(str(out_dir))
        (out_dir / "train_meta.json").write_text(
            json.dumps({"strategy": self.name, "samples": len(ctx.records)}, ensure_ascii=False),
            encoding="utf-8")
        synth = self._synthesize(torch, model, processor, val_records, speaker, out_dir)
        if synth:
            metrics["samplesWav"] = synth
        files = sorted(p.relative_to(out_dir).as_posix() for p in out_dir.rglob("*") if p.is_file())
        _hfp._report(ctx, "upload", 92)
        artifact = _hfp._upload(ctx, out_dir, files)
        artifact.metrics.update({"modality": "audio", "task": "text-to-speech", **metrics})
        ctx.log(f"[TTS] done metrics={metrics}")
        return artifact

    def _apply_lora(self, model: Any, ctx: TrainContext, LoraConfig: Any, get_peft_model: Any) -> Any:
        lora = ctx.config.lora
        try:
            cfg = LoraConfig(r=lora.r, lora_alpha=lora.alpha, lora_dropout=lora.dropout,
                             target_modules=list(_LORA_TARGETS))
            return get_peft_model(model, cfg)
        except Exception as ex:  # noqa: BLE001 - 目标层不匹配回退 all-linear
            logger.warning("[TTS] target=%s 不匹配（%s），回退 all-linear", _LORA_TARGETS, ex)
            cfg = LoraConfig(r=lora.r, lora_alpha=lora.alpha, lora_dropout=lora.dropout,
                             target_modules="all-linear")
            return get_peft_model(model, cfg)

    def _train_loop(self, ctx: TrainContext, torch: Any, model: Any, opt: Any, dataset: Any,
                    device: str, speaker: Any, start_step: int = 0) -> float:
        """逐样本训练（TTS 变长 mel，逐条前向以简化批内对齐）。"""
        import numpy as np  # noqa: PLC0415

        epochs = max(1, int(ctx.config.epochs))
        ctl = TrainControl.from_ctx(ctx, log=ctx.log)
        total_steps = max(1, len(dataset) * epochs)
        reporter = MetricsReporter(getattr(ctx, "progress", None), base=15, span=65)
        def writer(ckpt_dir: Any) -> None:
            control_support.save_state_for_ctx(
                ctx, ckpt_dir, optimizer=opt, step=step, epoch=epoch + 1, strategy=self.name,
                model_save=lambda d: model.save_pretrained(str(d)))
        last, step = 0.0, 0
        stopped = False
        for epoch in range(epochs):
            model.train()
            for i in range(len(dataset)):
                if step < start_step:
                    step += 1
                    continue
                item = dataset[i]
                batch = {
                    "input_ids": item["input_ids"][None].to(device),
                    "attention_mask": item["attention_mask"][None].to(device),
                    "labels": item["labels"][None].to(device),
                    "speaker_embeddings": speaker[None].to(device),
                }
                if item.get("decoder_attention_mask") is not None:
                    batch["decoder_attention_mask"] = item["decoder_attention_mask"][None].to(device)
                opt.zero_grad(set_to_none=True)
                out = model(**batch)
                out.loss.backward()
                opt.step()
                last = float(out.loss.detach().cpu())
                step += 1
                reporter.report(step, total_steps, {"loss": last, "epoch": epoch + 1})
                directives = ctl.tick(step=step, epoch=epoch + 1, optimizer=opt)
                if directives.save:
                    ctl.save(writer, step=step, epoch=epoch + 1, reason=directives.reason)
                if directives.stop:
                    stopped = True
                    break
            reporter.report(step, total_steps, {"loss": round(last, 6), "epoch": epoch + 1},
                            force=True)
            if stopped:
                break
        reporter.flush()
        return last

    def _synthesize(self, torch: Any, model: Any, processor: Any, records: list[dict[str, Any]],
                    speaker: Any, out_dir: Path) -> int:
        """训练后用 hifigan 合成若干 wav（失败不阻断）。"""
        if not records:
            return 0
        try:
            import soundfile as sf  # noqa: PLC0415
            from transformers import SpeechT5HifiGan  # noqa: PLC0415

            device = next(model.parameters()).device
            vocoder = SpeechT5HifiGan.from_pretrained(_VOCODER).to(device)
            model.eval()
            spk = speaker.to(device)
            count = 0
            for rec in records[:2]:
                enc = processor(text=rec.get("text") or "", return_tensors="pt")
                with torch.no_grad():
                    speech = model.generate_speech(enc["input_ids"].to(device), spk[None], vocoder=vocoder)
                sf.write(str(out_dir / f"sample_{count}.wav"), speech.cpu().numpy(), 16000)
                count += 1
            return count
        except Exception as ex:  # noqa: BLE001 - 合成失败不影响训练产物
            logger.warning("[TTS] 合成校验失败（忽略）：%s", ex)
            return 0

    def _val_ratio(self, ctx: TrainContext) -> float:
        hyper = getattr(ctx.spec, "hyperparams", None) or {}
        return float(hyper.get("val_ratio", 0.1) or 0.1)


register(STRATEGY, "tts-lora")(TtsLoraStrategy())
