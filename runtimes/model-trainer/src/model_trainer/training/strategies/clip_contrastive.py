# AI-MaaS - AI Model as a Service Platform
# Copyright (c) 2026 清如许 <solomonxu@163.com>
# SPDX-License-Identifier: Apache-2.0

"""图文对比（CLIP 风格）策略 + LoRA。

- 基模：`transformers` `CLIPModel`（openai/clip-vit-base-patch32；CPU 可用 tiny）；
- 数据：multimodal loader 记录 `{image_path, text}`，batch 内对称对比（其余为负样本）；
- LoRA：vision+text 注意力 `q_proj/v_proj`（不匹配回退 all-linear）；
- 损失：对称 InfoNCE（含可学习 logit_scale）；指标：双向 Recall@1/@5；
- 产物：双塔 LoRA adapter + processor + train_meta.json。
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
_LORA_TARGETS = ("q_proj", "v_proj")


def recall_at_k(sim: Any, k: int = 1) -> float:
    """给定 [N,N] 相似度矩阵，返回双向 Recall@k 的均值（对角线为正样本）。"""
    import numpy as np  # noqa: PLC0415

    s = np.asarray(sim)
    n = s.shape[0]
    if n == 0:
        return 0.0
    top_i2t = np.argsort(-s, axis=1)[:, :k]
    top_t2i = np.argsort(-s, axis=0)[:k, :]
    hit_i2t = sum(1 for i in range(n) if i in top_i2t[i])
    hit_t2i = sum(1 for j in range(n) if j in top_t2i[:, j])
    return (hit_i2t + hit_t2i) / (2 * n)


class _ImageTextDataset:
    """图文对数据集（返回 processor 张量化结果）。"""

    def __init__(self, records: list[dict[str, Any]], processor: Any) -> None:
        self._records = records
        self._processor = processor

    def __len__(self) -> int:
        return len(self._records)

    def __getitem__(self, idx: int) -> dict[str, Any]:
        from PIL import Image  # noqa: PLC0415

        rec = self._records[idx]
        image = Image.open(rec["image_path"]).convert("RGB")
        enc = self._processor(text=rec.get("text") or "", images=image, return_tensors="pt",
                              padding="max_length", truncation=True, max_length=77)
        return {k: v[0] for k, v in enc.items()}


def _collate(batch: list[dict[str, Any]], processor: Any) -> dict[str, Any]:
    """拼接样本为 batch 张量（processor 已按 max_length 定长，直接 stack）。"""
    import torch  # noqa: PLC0415

    return {k: torch.stack([b[k] for b in batch]) for k in batch[0].keys()}


@register(STRATEGY, "clip-contrastive")
class ClipContrastiveStrategy:
    """图文 CLIP 对比微调（name="clip-contrastive"）。"""

    name = "clip-contrastive"

    def train(self, ctx: TrainContext) -> TrainArtifact:
        import torch  # noqa: PLC0415
        from peft import LoraConfig, get_peft_model  # noqa: PLC0415
        from torch.utils.data import DataLoader  # noqa: PLC0415
        from transformers import CLIPModel, CLIPProcessor  # noqa: PLC0415

        _hfp._report(ctx, "prepare-data", 2)
        processor = CLIPProcessor.from_pretrained(ctx.base_src)
        model = CLIPModel.from_pretrained(ctx.base_src)
        ctx.log(f"[CLIP] start samples={len(ctx.records)} model={ctx.base_src}")
        model = self._apply_lora(model, ctx, LoraConfig, get_peft_model)
        resume = getattr(ctx, "resume_dir", None)
        if resume:
            restore_peft(model, Path(resume))
            ctx.log(f"从检查点恢复训练：{resume}")
        device = ctx.config.device
        model.to(device)
        _hfp._report(ctx, "model", 10)

        val = max(1, int(len(ctx.records) * self._val_ratio(ctx)))
        val_records, train_records = ctx.records[:val], ctx.records[val:] or ctx.records
        loader = DataLoader(_ImageTextDataset(train_records, processor),
                            batch_size=max(1, ctx.config.per_device_batch_size), shuffle=True,
                            collate_fn=lambda b: _collate(b, processor))
        opt = torch.optim.AdamW([p for p in model.parameters() if p.requires_grad],
                                lr=float(ctx.config.lr))
        state = control_support.load_state_for_ctx(ctx, optimizer=opt)
        loss = self._train_loop(ctx, torch, model, opt, loader, device,
                                int(state.step or 0))
        _hfp._report(ctx, "save", 85)
        metrics = {"samples": len(ctx.records), "trainLoss": round(loss, 6)}
        r = self._retrieval(torch, model, processor, val_records, device)
        if r:
            metrics.update(r)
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
        files = sorted(p.relative_to(out_dir).as_posix() for p in out_dir.rglob("*") if p.is_file())
        _hfp._report(ctx, "upload", 92)
        artifact = _hfp._upload(ctx, out_dir, files)
        artifact.metrics.update({"modality": "multimodal", "task": "image-text-retrieval", **metrics})
        ctx.log(f"[CLIP] done metrics={metrics}")
        return artifact

    def _apply_lora(self, model: Any, ctx: TrainContext, LoraConfig: Any, get_peft_model: Any) -> Any:
        lora = ctx.config.lora
        try:
            return get_peft_model(model, LoraConfig(r=lora.r, lora_alpha=lora.alpha,
                                                    lora_dropout=lora.dropout,
                                                    target_modules=list(_LORA_TARGETS)))
        except Exception as ex:  # noqa: BLE001
            logger.warning("[CLIP] target=%s 不匹配（%s），回退 all-linear", _LORA_TARGETS, ex)
            return get_peft_model(model, LoraConfig(r=lora.r, lora_alpha=lora.alpha,
                                                    lora_dropout=lora.dropout,
                                                    target_modules="all-linear"))

    def _train_loop(self, ctx: TrainContext, torch: Any, model: Any, opt: Any, loader: Any,
                    device: str, start_step: int = 0) -> float:
        epochs = max(1, int(ctx.config.epochs))
        ctl = TrainControl.from_ctx(ctx, log=ctx.log)
        total_steps = max(1, len(loader) * epochs)
        reporter = MetricsReporter(getattr(ctx, "progress", None), base=15, span=65)
        def writer(ckpt_dir: Any) -> None:
            control_support.save_state_for_ctx(
                ctx, ckpt_dir, optimizer=opt, step=step, epoch=epoch + 1, strategy=self.name,
                model_save=lambda d: model.save_pretrained(str(d)))
        last, step = 0.0, 0
        stopped = False
        for epoch in range(epochs):
            model.train()
            total, steps = 0.0, 0
            for batch in loader:
                if step < start_step:
                    step += 1
                    continue
                batch = {k: v.to(device) for k, v in batch.items()}
                opt.zero_grad(set_to_none=True)
                loss = self._contrastive_loss(torch, model, batch)
                loss.backward()
                opt.step()
                total += float(loss.detach().cpu())
                steps += 1
                step += 1
                reporter.report(step, total_steps, {"loss": float(loss.detach()), "epoch": epoch + 1})
                directives = ctl.tick(step=step, epoch=epoch + 1, optimizer=opt)
                if directives.save:
                    ctl.save(writer, step=step, epoch=epoch + 1, reason=directives.reason)
                if directives.stop:
                    stopped = True
                    break
            last = total / max(1, steps)
            reporter.report(step, total_steps, {"loss": round(last, 6), "epoch": epoch + 1},
                            force=True)
            if stopped:
                break
        reporter.flush()
        return last

    def _contrastive_loss(self, torch: Any, model: Any, batch: dict[str, Any]) -> Any:
        """对称 InfoNCE：图→文 + 文→图。"""
        img = model.get_image_features(pixel_values=batch["pixel_values"])
        txt = model.get_text_features(input_ids=batch["input_ids"],
                                      attention_mask=batch.get("attention_mask"))
        img = img / img.norm(dim=-1, keepdim=True)
        txt = txt / txt.norm(dim=-1, keepdim=True)
        logits = (model.logit_scale.exp() * img @ txt.t())
        labels = torch.arange(img.shape[0], device=img.device)
        import torch.nn.functional as F  # noqa: PLC0415

        return (F.cross_entropy(logits, labels) + F.cross_entropy(logits.t(), labels)) / 2

    def _retrieval(self, torch: Any, model: Any, processor: Any, records: list[dict[str, Any]],
                   device: str) -> dict[str, float]:
        if len(records) < 2:
            return {}
        import numpy as np  # noqa: PLC0415
        from torch.utils.data import DataLoader  # noqa: PLC0415

        model.eval()
        ds = _ImageTextDataset(records, processor)
        loader = DataLoader(ds, batch_size=min(16, len(records)),
                            collate_fn=lambda b: _collate(b, processor))
        imgs, txts = [], []
        with torch.no_grad():
            for batch in loader:
                batch = {k: v.to(device) for k, v in batch.items()}
                i = model.get_image_features(pixel_values=batch["pixel_values"])
                t = model.get_text_features(input_ids=batch["input_ids"],
                                            attention_mask=batch.get("attention_mask"))
                imgs.append((i / i.norm(dim=-1, keepdim=True)).cpu().numpy())
                txts.append((t / t.norm(dim=-1, keepdim=True)).cpu().numpy())
        sim = np.concatenate(imgs) @ np.concatenate(txts).T
        return {"recall@1": round(recall_at_k(sim, 1), 6), "recall@5": round(recall_at_k(sim, 5), 6)}

    def _val_ratio(self, ctx: TrainContext) -> float:
        hyper = getattr(ctx.spec, "hyperparams", None) or {}
        return float(hyper.get("val_ratio", 0.2) or 0.2)


register(STRATEGY, "clip-contrastive")(ClipContrastiveStrategy())
