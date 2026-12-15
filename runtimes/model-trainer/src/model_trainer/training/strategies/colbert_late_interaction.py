# AI-MaaS - AI Model as a Service Platform
# Copyright (c) 2026 清如许 <solomonxu@163.com>
# SPDX-License-Identifier: Apache-2.0

"""ColBERT late-interaction 检索策略（复用 pair loader 的 query/positive/negative）。

- 编码器：transformers `AutoModel`（BERT 系）+ 线性投影到低维（ColBERT dim）；
- 交互：token 级 **MaxSim**（query 每个 token 在 doc 上的最大内积之和）；
- 训练：三元组 listwise（pos vs neg）交叉熵；可选 LoRA（retrieval 位置）；
- 指标：Recall@1、MRR（query→positive 优于 negative 的比例）。
- 产物：投影权重 + LoRA adapter（如有）+ tokenizer + train_meta.json。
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
_LORA_TARGETS = ("query", "value")


def maxsim(query: Any, doc: Any, q_mask: Any, d_mask: Any) -> Any:
    """MaxSim：query 每 token 对 doc 的最大内积之和（`query`/`doc` 已 L2 归一化）。"""
    sim = query @ doc.transpose(1, 2)            # [B, Lq, Ld]
    sim = sim.masked_fill(d_mask[:, None, :] == 0, -1e4)
    best = sim.max(dim=2).values                 # [B, Lq]
    best = best.masked_fill(q_mask == 0, 0.0)
    return best.sum(dim=1)                       # [B]


def retrieval_metrics(pos: list[float], neg: list[float]) -> dict[str, float]:
    """正样本优于负样本的比例（Recall@1）与 MRR。"""
    n = len(pos)
    if n == 0:
        return {}
    wins = sum(1 for p, g in zip(pos, neg) if p > g)
    mrr = sum(1.0 if p > g else 0.5 for p, g in zip(pos, neg)) / n
    return {"recall@1": round(wins / n, 6), "mrr": round(mrr, 6)}


@register(STRATEGY, "colbert")
class ColbertStrategy:
    """ColBERT late-interaction 检索（name="colbert"）。"""

    name = "colbert"

    def train(self, ctx: TrainContext) -> TrainArtifact:
        import torch  # noqa: PLC0415
        from transformers import AutoModel, AutoTokenizer  # noqa: PLC0415

        _hfp._report(ctx, "prepare-data", 2)
        dim = int((getattr(ctx.spec, "hyperparams", None) or {}).get("colbert_dim", 128) or 128)
        tokenizer = AutoTokenizer.from_pretrained(ctx.base_src, trust_remote_code=True)
        resume = Path(ctx.resume_dir) if getattr(ctx, "resume_dir", None) else None
        is_adapter = bool(resume and (resume / "adapter_config.json").exists())
        if resume and not is_adapter:
            encoder = AutoModel.from_pretrained(str(resume), trust_remote_code=True)
        else:
            encoder = AutoModel.from_pretrained(ctx.base_src, trust_remote_code=True)
            encoder = self._apply_lora(encoder, ctx)
            if resume and is_adapter:
                restore_peft(encoder, resume)
                ctx.log(f"从检查点恢复训练：{resume}")
        hidden = int(getattr(encoder.config, "hidden_size", 768))
        proj = torch.nn.Linear(hidden, dim)
        proj_ckpt = resume / "colbert_proj.pt" if resume else None
        if proj_ckpt is not None and proj_ckpt.exists():
            proj.load_state_dict(torch.load(proj_ckpt, map_location="cpu"))
            ctx.log(f"已恢复 ColBERT 投影权重：{proj_ckpt}")
        device = ctx.config.device
        encoder.to(device)
        proj.to(device)
        ctx.log(f"[COLBERT] start samples={len(ctx.records)} model={ctx.base_src} dim={dim}")
        _hfp._report(ctx, "model", 10)

        params = [p for p in encoder.parameters() if p.requires_grad] + list(proj.parameters())
        opt = torch.optim.AdamW(params, lr=float(ctx.config.lr))
        state = control_support.load_state_for_ctx(ctx, optimizer=opt)
        val = max(1, int(len(ctx.records) * self._val_ratio(ctx)))
        val_records, train_records = ctx.records[:val], ctx.records[val:] or ctx.records
        loss = self._train_loop(ctx, torch, encoder, proj, tokenizer, opt, train_records, device,
                                max(1, int(ctx.config.per_device_batch_size)),
                                int(state.step or 0))
        _hfp._report(ctx, "save", 85)
        metrics = {"samples": len(ctx.records), "trainLoss": round(loss, 6)}
        metrics.update(self._evaluate(torch, encoder, proj, tokenizer, val_records, device))
        if not ctx.main_process:
            _hfp._report(ctx, "cleanup", 99)
            return TrainArtifact(uri="", checksum="", size_bytes=0, files=[], metrics={})

        out_dir = ctx.work / "adapter"
        out_dir.mkdir(parents=True, exist_ok=True)
        encoder.save_pretrained(str(out_dir))               # LoRA adapter（未启用者为全量）
        torch.save(proj.state_dict(), str(out_dir / "colbert_proj.pt"))
        tokenizer.save_pretrained(str(out_dir))
        (out_dir / "train_meta.json").write_text(
            json.dumps({"strategy": self.name, "dim": dim, "samples": len(ctx.records)},
                       ensure_ascii=False), encoding="utf-8")
        files = sorted(p.relative_to(out_dir).as_posix() for p in out_dir.rglob("*") if p.is_file())
        _hfp._report(ctx, "upload", 92)
        artifact = _hfp._upload(ctx, out_dir, files)
        artifact.metrics.update({"modality": "text", "task": "retrieval", **metrics})
        ctx.log(f"[COLBERT] done metrics={metrics}")
        return artifact

    def _apply_lora(self, encoder: Any, ctx: TrainContext) -> Any:
        lora = ctx.config.lora
        try:
            from peft import LoraConfig, get_peft_model  # noqa: PLC0415

            return get_peft_model(encoder, LoraConfig(r=lora.r, lora_alpha=lora.alpha,
                                                      lora_dropout=lora.dropout,
                                                      target_modules=list(_LORA_TARGETS)))
        except Exception as ex:  # noqa: BLE001 - 目标层不匹配则以全量编码器训练
            logger.warning("[COLBERT] LoRA 不可用（%s），改为全量编码器训练", ex)
            return encoder

    def _encode(self, torch: Any, encoder: Any, proj: Any, tokenizer: Any, texts: list[str],
                device: str, max_len: int) -> tuple[Any, Any]:
        enc = tokenizer(texts, padding=True, truncation=True, max_length=max_len, return_tensors="pt").to(device)
        with torch.set_grad_enabled(torch.is_grad_enabled()):
            hidden = encoder(**enc).last_hidden_state
            emb = proj(hidden)
            emb = torch.nn.functional.normalize(emb, dim=-1)
        return emb, enc["attention_mask"]

    def _train_loop(self, ctx: TrainContext, torch: Any, encoder: Any, proj: Any, tokenizer: Any,
                    opt: Any, records: list[dict[str, Any]], device: str, batch: int,
                    start_step: int = 0) -> float:
        import torch.nn.functional as F  # noqa: PLC0415

        max_len = int((getattr(ctx.spec, "hyperparams", None) or {}).get("max_seq_len", 128) or 128)
        epochs = max(1, int(ctx.config.epochs))
        ctl = TrainControl.from_ctx(ctx, log=ctx.log)
        total_steps = max(1, ((len(records) + batch - 1) // batch) * epochs)
        reporter = MetricsReporter(getattr(ctx, "progress", None), base=15, span=65)
        def writer(ckpt_dir: Path) -> None:
            def save_model(d: Path) -> None:
                encoder.save_pretrained(str(d))
                torch.save(proj.state_dict(), str(d / "colbert_proj.pt"))
            control_support.save_state_for_ctx(
                ctx, ckpt_dir, optimizer=opt, step=step, epoch=epoch + 1, strategy=self.name,
                model_save=save_model)
        last, step = 0.0, 0
        stopped = False
        for epoch in range(epochs):
            encoder.train()
            proj.train()
            total, steps = 0.0, 0
            for i in range(0, len(records), batch):
                if step < start_step:
                    step += 1
                    continue
                chunk = records[i:i + batch]
                q, qm = self._encode(torch, encoder, proj, tokenizer,
                                     [r.get("query", "") for r in chunk], device, max_len)
                p, pm = self._encode(torch, encoder, proj, tokenizer,
                                     [r.get("positive", "") for r in chunk], device, max_len)
                n, nm = self._encode(torch, encoder, proj, tokenizer,
                                     [r.get("negative", "") for r in chunk], device, max_len)
                scores = torch.stack([maxsim(q, p, qm, pm), maxsim(q, n, qm, nm)], dim=1)  # [B,2]
                loss = F.cross_entropy(scores, torch.zeros(len(chunk), dtype=torch.long, device=device))
                opt.zero_grad(set_to_none=True)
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

    def _evaluate(self, torch: Any, encoder: Any, proj: Any, tokenizer: Any,
                  records: list[dict[str, Any]], device: str) -> dict[str, float]:
        if not records:
            return {}
        encoder.eval()
        proj.eval()
        with torch.no_grad():
            q, qm = self._encode(torch, encoder, proj, tokenizer,
                                 [r.get("query", "") for r in records], device, 128)
            p, pm = self._encode(torch, encoder, proj, tokenizer,
                                 [r.get("positive", "") for r in records], device, 128)
            n, nm = self._encode(torch, encoder, proj, tokenizer,
                                 [r.get("negative", "") for r in records], device, 128)
            pos = maxsim(q, p, qm, pm).cpu().tolist()
            neg = maxsim(q, n, qm, nm).cpu().tolist()
        return retrieval_metrics(pos, neg)

    def _val_ratio(self, ctx: TrainContext) -> float:
        hyper = getattr(ctx.spec, "hyperparams", None) or {}
        return float(hyper.get("val_ratio", 0.1) or 0.1)


register(STRATEGY, "colbert")(ColbertStrategy())
