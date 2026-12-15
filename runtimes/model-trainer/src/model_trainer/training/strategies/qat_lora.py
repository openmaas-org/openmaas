# AI-MaaS - AI Model as a Service Platform
# Copyright (c) 2026 清如许 <solomonxu@163.com>
# SPDX-License-Identifier: Apache-2.0

"""量化感知训练（QAT）+ LoRA。

- 基模 + LoRA；训练中对 Linear 权重做 **int8 伪量化（per-channel）**：
  `w_q = round(clamp(w/s)) * s`，前向用 `w + (w_q - w).detach()`（STE 直通梯度）；
- 纯 torch 实现，CPU/ROCm 通用；LoRA 参数不量化；
- 产物：LoRA adapter + qparams.json（每层 scale）+ train_meta.json；指标 loss/perplexity。
"""

from __future__ import annotations

import json
import logging
import types
from pathlib import Path
from typing import Any

from model_trainer.training.checkpoint import restore_peft
from model_trainer.training.control import TrainControl
from model_trainer.metrics.report import MetricsReporter
from model_trainer.training.strategies import control_support
from model_trainer.config.registry import STRATEGY, register
from model_trainer.training.contracts import TrainContext
from model_trainer.training.strategies.hf_peft import HfPeftStrategy, _torch_dtype
from model_trainer.training.types import TrainArtifact

logger = logging.getLogger(__name__)

_hfp = HfPeftStrategy()


def fake_quant_weight(weight: Any, bits: int = 8) -> Any:
    """per-output-channel 对称伪量化（带 STE 直通梯度）。"""
    import torch  # noqa: PLC0415

    qmax = 2 ** (bits - 1) - 1
    scale = weight.detach().abs().amax(dim=1, keepdim=True).clamp_min(1e-8) / qmax
    wq = torch.round(weight / scale).clamp(-qmax, qmax) * scale
    return weight + (wq - weight).detach()


def patch_linear_quant(model: Any, bits: int, skip_names: tuple[str, ...] = ("lm_head",)) -> int:
    """把所有 nn.Linear（除 skip）前向替换为伪量化权重；返回打补丁层数。"""
    import torch.nn as nn  # noqa: PLC0415

    patched = 0
    for name, mod in model.named_modules():
        if not isinstance(mod, nn.Linear):
            continue
        if any(s in name for s in skip_names):
            continue

        def _forward(self: Any, x: Any, _bits: int = bits) -> Any:  # noqa: ANN401
            import torch.nn.functional as F  # noqa: PLC0415

            return F.linear(x, fake_quant_weight(self.weight, _bits), self.bias)

        mod.forward = types.MethodType(_forward, mod)
        patched += 1
    return patched


@register(STRATEGY, "qat-lora")
class QatLoraStrategy:
    """QAT + LoRA（name="qat-lora"）。"""

    name = "qat-lora"

    def train(self, ctx: TrainContext) -> TrainArtifact:
        import torch  # noqa: PLC0415
        import torch.nn.functional as F  # noqa: PLC0415
        from peft import LoraConfig, get_peft_model  # noqa: PLC0415
        from torch.utils.data import DataLoader  # noqa: PLC0415
        from transformers import AutoModelForCausalLM, AutoTokenizer  # noqa: PLC0415

        _hfp._report(ctx, "prepare-data", 2)
        hyper = dict(getattr(ctx.spec, "hyperparams", None) or {})
        bits = int(hyper.get("bits", 8) or 8)
        max_len = int(getattr(ctx.config, "max_seq_len", 256) or 256)
        dtype = _torch_dtype(torch, _hfp._effective_precision(ctx))
        tokenizer = AutoTokenizer.from_pretrained(ctx.base_src, trust_remote_code=True)
        if tokenizer.pad_token is None:
            tokenizer.pad_token = tokenizer.eos_token
        model = AutoModelForCausalLM.from_pretrained(ctx.base_src, torch_dtype=dtype,
                                                     trust_remote_code=True)
        model.config.use_cache = False
        lora = ctx.config.lora
        try:
            model = get_peft_model(model, LoraConfig(
                r=lora.r, lora_alpha=lora.alpha, lora_dropout=lora.dropout,
                target_modules=list(lora.target_modules), task_type="CAUSAL_LM"))
        except Exception as ex:  # noqa: BLE001
            logger.warning("[QAT] target=%s 不匹配（%s），回退 all-linear", lora.target_modules, ex)
            model = get_peft_model(model, LoraConfig(
                r=lora.r, lora_alpha=lora.alpha, lora_dropout=lora.dropout,
                target_modules="all-linear", task_type="CAUSAL_LM"))
        patched = patch_linear_quant(model, bits)
        resume = getattr(ctx, "resume_dir", None)
        if resume:
            restore_peft(model, Path(resume))
            ctx.log(f"从检查点恢复训练：{resume}")
        device = ctx.config.device
        model.to(device)
        ctx.log(f"[QAT] start samples={len(ctx.texts)} model={ctx.base_src} bits={bits} "
                f"quantizedLayers={patched}")
        _hfp._report(ctx, "model", 10)

        ds = _TokenDataset(ctx.texts, tokenizer, max_len)
        loader = DataLoader(ds, batch_size=max(1, ctx.config.per_device_batch_size), shuffle=True)
        opt = torch.optim.AdamW([p for p in model.parameters() if p.requires_grad],
                                lr=float(ctx.config.lr))
        state = control_support.load_state_for_ctx(ctx, optimizer=opt)
        loss = self._loop(ctx, torch, F, model, opt, loader, device,
                          int(state.step or 0))
        _hfp._report(ctx, "save", 85)
        ppl = round(float(torch.exp(torch.tensor(min(loss, 20.0)))), 4)
        metrics = {"samples": len(ctx.texts), "trainLoss": round(loss, 6), "perplexity": ppl,
                   "bits": bits, "quantizedLayers": patched}
        if not ctx.main_process:
            _hfp._report(ctx, "cleanup", 99)
            return TrainArtifact(uri="", checksum="", size_bytes=0, files=[], metrics={})
        artifact = self._save(ctx, model, metrics)
        ctx.log(f"[QAT] done metrics={metrics}")
        return artifact

    def _loop(self, ctx: TrainContext, torch: Any, F: Any, model: Any, opt: Any, loader: Any,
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
                labels = batch["input_ids"].clone()
                logits = model(**batch).logits
                loss = F.cross_entropy(logits[:, :-1, :].reshape(-1, logits.size(-1)),
                                       labels[:, 1:].reshape(-1), ignore_index=-100)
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

    def _save(self, ctx: TrainContext, model: Any, metrics: dict[str, Any]) -> TrainArtifact:
        out_dir = ctx.work / "adapter"
        out_dir.mkdir(parents=True, exist_ok=True)
        model.save_pretrained(str(out_dir))
        scales: dict[str, float] = {}
        for name, mod in model.named_modules():
            w = getattr(mod, "weight", None)
            if w is not None and getattr(w, "dim", lambda: 0)() == 2:
                scales[name] = float(w.detach().abs().amax().cpu())
        (out_dir / "qparams.json").write_text(json.dumps(scales, ensure_ascii=False), encoding="utf-8")
        (out_dir / "train_meta.json").write_text(
            json.dumps({"strategy": self.name, **metrics}, ensure_ascii=False), encoding="utf-8")
        files = sorted(p.relative_to(out_dir).as_posix() for p in out_dir.rglob("*") if p.is_file())
        _hfp._report(ctx, "upload", 92)
        artifact = _hfp._upload(ctx, out_dir, files)
        artifact.metrics.update({"modality": "text", "task": "qat", **metrics})
        return artifact


class _TokenDataset:
    """文本 → 定长 token 数据集。"""

    def __init__(self, texts: list[str], tokenizer: Any, max_len: int) -> None:
        self._items = [tokenizer(t, truncation=True, max_length=max_len, padding="max_length",
                                 return_tensors="pt") for t in texts]

    def __len__(self) -> int:
        return len(self._items)

    def __getitem__(self, idx: int) -> dict[str, Any]:
        return {k: v[0] for k, v in self._items[idx].items()}


register(STRATEGY, "qat-lora")(QatLoraStrategy())
