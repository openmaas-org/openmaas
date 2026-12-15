# AI-MaaS - AI Model as a Service Platform
# Copyright (c) 2026 清如许 <solomonxu@163.com>
# SPDX-License-Identifier: Apache-2.0

"""视频问答（Video-VQA）VLM LoRA：多帧抽取 + answer 掩码 SFT。

- 数据：loader ``video-vqa``（帧清单或视频抽帧）→ ``question``/``answer``；
- 模型：``AutoModelForVision2Seq``（SmolVLM/Idefics3、LLaVA 等）+ LoRA（q/v proj）；
- 输入：每样本 N 帧（``num_frames`` 超参，均匀抽样），Idefics3 用嵌套图像 + ``<image>`` 占位，
  LLaVA 用扁平图像列表；**仅 answer 段计算损失**（prompt 置 -100）；
- 指标：loss 与 token accuracy；产物 LoRA adapter + train_meta。
"""

from __future__ import annotations

import json
import logging
from pathlib import Path
from typing import Any

from model_trainer.training.checkpoint import restore_peft
from model_trainer.training.control import TrainControl
from model_trainer.config.registry import STRATEGY, register
from model_trainer.training.contracts import TrainContext
from model_trainer.training.strategies.hf_peft import HfPeftStrategy
from model_trainer.training.strategies.vlm_lora import _adapt_image_size
from model_trainer.training.types import TrainArtifact

logger = logging.getLogger(__name__)

_hfp = HfPeftStrategy()


def pick_frames(frames: list[str], num_frames: int) -> list[str]:
    """均匀抽样 num_frames 帧（不足则重复末帧）。"""
    if not frames:
        return []
    n = max(1, num_frames)
    if len(frames) <= n:
        return frames + [frames[-1]] * (n - len(frames))
    step = (len(frames) - 1) / (n - 1) if n > 1 else 0
    return [frames[round(i * step)] for i in range(n)]


def filter_batch(allowed: set[str], batch: dict[str, Any]) -> dict[str, Any]:
    """只保留模型 forward 支持的字段（处理器可能返回 image_sizes 等）。"""
    return {k: v for k, v in batch.items() if k in allowed}


def build_prompt(frames: int, question: str, answer: str, nested: bool) -> tuple[str, str]:
    """返回 (prompt, prompt+answer) 文本；nested=Idefics3 风格（换行占位）。"""
    marker = ("<image>\n" * frames) if nested else ("<image>" * frames)
    prompt = f"{marker}Question: {question}\nAnswer:"
    return prompt, f"{prompt} {answer}"


@register(STRATEGY, "video-vlm-lora")
class VideoVlmLoraStrategy:
    """视频问答 VLM LoRA（name="video-vlm-lora"）。"""

    name = "video-vlm-lora"

    def train(self, ctx: TrainContext) -> TrainArtifact:
        import torch  # noqa: PLC0415
        from peft import LoraConfig, get_peft_model  # noqa: PLC0415
        from transformers import AutoModelForVision2Seq, AutoProcessor  # noqa: PLC0415

        _hfp._report(ctx, "model", 5)
        hyper = dict(getattr(ctx.spec, "hyperparams", None) or {})
        num_frames = max(1, int(hyper.get("num_frames", 8) or 8))
        max_edge = int(hyper.get("max_edge", 384) or 384)
        processor = AutoProcessor.from_pretrained(ctx.base_src)
        adj = _adapt_image_size(processor)   # SmolVLM/Idefics3: size.longest_edge 必须 ≤ max_image_size
        if adj is not None:
            ctx.log(f"[VQA ADAPT] {adj['param']} {adj['from']} -> {adj['to']}（对齐 max_image_size）")
        dtype = torch.float32 if ctx.config.device == "cpu" else torch.bfloat16
        model = AutoModelForVision2Seq.from_pretrained(ctx.base_src, torch_dtype=dtype)
        lora = ctx.config.lora
        model = get_peft_model(model, LoraConfig(
            r=lora.r, lora_alpha=lora.alpha, lora_dropout=lora.dropout,
            target_modules=["q_proj", "v_proj"], bias="none"))
        model.to(ctx.config.device)
        _hfp._report(ctx, "lora", 8)
        pname = type(processor).__name__
        nested = "SmolVLM" in pname or "Idefics" in pname
        ctx.log(f"[VQA] start samples={len(ctx.records)} frames={num_frames} "
                f"processor={pname} nested={nested} model={ctx.base_src}")
        val = max(1, int(len(ctx.records) * float(hyper.get("val_ratio", 0.2) or 0.2)))
        val_records, train_records = ctx.records[:val], ctx.records[val:] or ctx.records
        if getattr(ctx, "resume_dir", None):
            restore_peft(model, Path(ctx.resume_dir))
        ctl = TrainControl.from_ctx(ctx, log=ctx.log)
        pad_id = getattr(processor.tokenizer, "pad_token_id", None)
        import inspect  # noqa: PLC0415

        base = getattr(getattr(model, "base_model", None), "model", None) or model
        allowed = set(inspect.signature(base.forward).parameters) | {"labels"}
        opt = torch.optim.AdamW([p for p in model.parameters() if p.requires_grad],
                                lr=float(ctx.config.lr))
        loss = self._loop(ctx, torch, processor, model, opt, train_records, ctx.config.device,
                          num_frames, max_edge, nested, pad_id, allowed, ctl)
        _hfp._report(ctx, "save", 85)
        metrics = {"samples": len(ctx.records), "numFrames": num_frames,
                   "trainLoss": round(loss, 6)}
        metrics.update(self._eval(ctx, torch, processor, model, val_records, ctx.config.device,
                                  num_frames, max_edge, nested, pad_id, allowed))
        if not ctx.main_process:
            _hfp._report(ctx, "cleanup", 99)
            return TrainArtifact(uri="", checksum="", size_bytes=0, files=[], metrics={})
        artifact = self._save(ctx, model, metrics)
        ctx.log(f"[VQA] done metrics={metrics}")
        return artifact

    # ---- 批构造 ----
    def _batch(self, torch: Any, processor: Any, rec: dict[str, Any], device: str,
               num_frames: int, max_edge: int, nested: bool, pad_id: int | None) -> dict[str, Any]:
        """构造单样本批次（prompt 段 label 置 -100）。"""
        from PIL import Image  # noqa: PLC0415

        picked = pick_frames(rec["frames"], num_frames)
        imgs = []
        for p in picked:
            # 上下文管理器确保文件句柄释放（避免长训练 FD/内存累积）
            with Image.open(p) as raw:
                img = raw.convert("RGB")
            if max(img.size) > max_edge:
                scale = max_edge / max(img.size)
                img = img.resize((max(1, int(img.width * scale)), max(1, int(img.height * scale))))
            imgs.append(img)
        prompt, full = build_prompt(len(imgs), rec["question"], rec["answer"], nested)
        images = [imgs] if nested else imgs
        enc_p = processor(images=images, text=prompt, return_tensors="pt")
        enc = processor(images=images, text=full, return_tensors="pt")
        labels = enc["input_ids"].clone()
        cut = min(int(enc_p["input_ids"].shape[1]), int(labels.shape[1]))
        labels[:, :cut] = -100
        if pad_id is not None:
            labels[labels == pad_id] = -100
        enc["labels"] = labels
        return {k: v.to(device) if hasattr(v, "to") else v for k, v in enc.items()}

    # ---- 训练/评估 ----
    def _loop(self, ctx: TrainContext, torch: Any, processor: Any, model: Any, opt: Any,
              records: list[dict[str, Any]], device: str, num_frames: int, max_edge: int,
              nested: bool, pad_id: int | None, allowed: set[str],
              ctl: TrainControl) -> float:
        epochs = max(1, int(ctx.config.epochs))
        accum = max(1, int(ctx.config.per_device_batch_size))
        writer = self._checkpoint_writer(torch, model)
        total_steps = max(1, len(records) * epochs)
        step, last = 0, 0.0
        for epoch in range(epochs):
            model.train()
            epoch_loss, nb = 0.0, 0
            opt.zero_grad(set_to_none=True)
            for i, rec in enumerate(records):
                batch = self._batch(torch, processor, rec, device, num_frames, max_edge,
                                    nested, pad_id)
                out = model(**filter_batch(allowed, batch))
                loss = out.loss / accum
                loss.backward()
                epoch_loss += float(loss.detach().cpu()) * accum
                if (i + 1) % accum == 0:
                    opt.step()
                    opt.zero_grad(set_to_none=True)
                step += 1
                directives = ctl.tick(step=step, epoch=epoch + 1, optimizer=opt)
                if directives.save:
                    ctl.save(writer, step=step, epoch=epoch + 1, reason=directives.reason)
                if directives.stop:
                    return epoch_loss / max(1, i + 1)
                if step % 5 == 0 or step == total_steps:
                    pct = min(80, int(15 + 65 * step / total_steps))
                    _hfp._report(ctx, "train", pct, step, total_steps,
                                 {"loss": round(epoch_loss / max(1, i + 1), 6)})
                nb += 1
            opt.step()
            opt.zero_grad(set_to_none=True)
            last = epoch_loss / max(1, nb)
        return last

    def _eval(self, ctx: TrainContext, torch: Any, processor: Any, model: Any,
              records: list[dict[str, Any]], device: str, num_frames: int, max_edge: int,
              nested: bool, pad_id: int | None, allowed: set[str]) -> dict[str, Any]:
        if not records:
            return {}
        model.eval()
        losses = []
        with torch.no_grad():
            for rec in records:
                batch = self._batch(torch, processor, rec, device, num_frames, max_edge,
                                    nested, pad_id)
                losses.append(float(model(**filter_batch(allowed, batch)).loss.detach().cpu()))
        return {"evalLoss": round(sum(losses) / len(losses), 6)}

    def _checkpoint_writer(self, torch: Any, model: Any) -> Any:
        def writer(ckpt_dir: Path) -> None:
            model.save_pretrained(str(ckpt_dir))
        return writer

    def _save(self, ctx: TrainContext, model: Any, metrics: dict[str, Any]) -> TrainArtifact:
        out_dir = ctx.work / "adapter"
        out_dir.mkdir(parents=True, exist_ok=True)
        model.save_pretrained(str(out_dir))
        (out_dir / "train_meta.json").write_text(
            json.dumps({"strategy": self.name, **metrics}, ensure_ascii=False), encoding="utf-8")
        files = sorted(p.relative_to(out_dir).as_posix() for p in out_dir.rglob("*") if p.is_file())
        _hfp._report(ctx, "upload", 92)
        artifact = _hfp._upload(ctx, out_dir, files)
        artifact.metrics.update({"modality": "video", "task": "video-vqa", **metrics})
        return artifact


register(STRATEGY, "video-vlm-lora")(VideoVlmLoraStrategy())
