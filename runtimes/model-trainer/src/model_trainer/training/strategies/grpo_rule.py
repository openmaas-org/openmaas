# AI-MaaS - AI Model as a Service Platform
# Copyright (c) 2026 清如许 <solomonxu@163.com>
# SPDX-License-Identifier: Apache-2.0

"""GRPO（规则奖励）最小实现（研究性，ADR-0016）。

单 job 内自包含：`rollout`（组采样）→ `reward`（规则）→ `advantage`（组内相对）→ `update`。
CPU 仅极小模型 demo；常规训练需 ROCm/GPU。步数/组大小/生成长度均有上限。
"""

from __future__ import annotations

import logging
import os
from pathlib import Path
from typing import Any

from model_trainer.training.control import TrainControl
from model_trainer.metrics.report import MetricsReporter
from model_trainer.training.strategies import control_support
from model_trainer.config.registry import STRATEGY, register
from model_trainer.training.contracts import TrainContext
from model_trainer.training.strategies.hf_peft import HfPeftStrategy
from model_trainer.training.types import TrainArtifact

logger = logging.getLogger(__name__)

_hfp = HfPeftStrategy()


def rule_reward(text: str, answer: str, mode: str = "contains") -> float:
    """规则奖励：contains（包含答案）/ exact（规范化后相等）。"""
    t = (text or "").strip().lower()
    a = (answer or "").strip().lower()
    if not a:
        return 0.0
    if mode == "exact":
        return 1.0 if t == a else 0.0
    return 1.0 if a in t else 0.0


@register(STRATEGY, "grpo-rule")
class GrpoRuleStrategy:
    """GRPO + 规则奖励（name="grpo-rule"）。"""

    name = "grpo-rule"

    def train(self, ctx: TrainContext) -> TrainArtifact:
        import torch  # noqa: PLC0415
        from transformers import AutoModelForCausalLM, AutoTokenizer  # noqa: PLC0415

        group = int(os.environ.get("MAAS_GRPO_GROUP", "4"))
        max_new = int(os.environ.get("MAAS_GRPO_MAX_NEW_TOKENS", "32"))
        max_steps = int(os.environ.get("MAAS_GRPO_MAX_STEPS", str(max(1, len(ctx.records)))))
        mode = os.environ.get("MAAS_GRPO_REWARD", "contains")
        _hfp._report(ctx, "model", 5)
        ctx.log(f"[GRPO] start samples={len(ctx.records)} group={group} steps={max_steps}")

        tokenizer = AutoTokenizer.from_pretrained(ctx.base_src)
        if tokenizer.pad_token is None:
            tokenizer.pad_token = tokenizer.eos_token
        resume = getattr(ctx, "resume_dir", None)
        model = AutoModelForCausalLM.from_pretrained(str(resume) if resume else ctx.base_src).to(ctx.config.device)
        if resume:
            ctx.log(f"从检查点恢复训练：{resume}")
        optimizer = torch.optim.AdamW([p for p in model.parameters() if p.requires_grad], lr=ctx.config.lr)
        state = control_support.load_state_for_ctx(ctx, optimizer=optimizer)
        start_step = int(state.step or 0)
        model.train()

        ctl = TrainControl.from_ctx(ctx, log=ctx.log)
        reporter = MetricsReporter(getattr(ctx, "progress", None), base=10, span=75)
        def writer(ckpt_dir: Any) -> None:
            control_support.save_state_for_ctx(
                ctx, ckpt_dir, optimizer=optimizer, step=step + 1, epoch=1.0,
                strategy=self.name, model_save=lambda d: model.save_pretrained(str(d)))
        total = max(1, max_steps)
        for step in range(max_steps):
            if step < start_step:
                continue
            rec = ctx.records[step % len(ctx.records)]
            prompt = rec.get("prompt") or rec.get("query") or rec.get("text") or ""
            answer = rec.get("answer") or rec.get("reference") or rec.get("response") or ""
            loss, mean_reward = self._grpo_step(ctx, torch, model, tokenizer, prompt, answer,
                                                group, max_new, mode)
            optimizer.zero_grad(set_to_none=True)
            loss.backward()
            optimizer.step()
            reporter.report(step + 1, total, {
                "loss": float(loss.detach().cpu()), "reward": mean_reward, "epoch": 1.0})
            directives = ctl.tick(step=step + 1, epoch=1.0, optimizer=optimizer)
            if directives.save:
                ctl.save(writer, step=step + 1, epoch=1.0, reason=directives.reason)
            if directives.stop:
                break

        reporter.flush()
        _hfp._report(ctx, "save", 88)
        if not ctx.main_process:
            _hfp._report(ctx, "cleanup", 99)
            return TrainArtifact(uri="", checksum="", size_bytes=0, files=[], metrics={})
        adapter_dir = ctx.work / "adapter"
        model.save_pretrained(str(adapter_dir))
        files = sorted(p.relative_to(adapter_dir).as_posix()
                       for p in adapter_dir.rglob("*") if p.is_file())
        _hfp._report(ctx, "upload", 92)
        artifact = _hfp._upload(ctx, adapter_dir, files)
        artifact.metrics.update({"modality": "text", "task": "rl-grpo", "steps": max_steps})
        ctx.log(f"[GRPO] done steps={max_steps}")
        return artifact

    def _grpo_step(self, ctx: TrainContext, torch: Any, model: Any, tokenizer: Any,
                   prompt: str, answer: str, group: int, max_new: int, mode: str):  # noqa: ANN201
        enc = tokenizer(prompt, return_tensors="pt").to(ctx.config.device)
        _hfp._report(ctx, "rollout", 10, None, None, {"group": group})
        with torch.no_grad():
            seqs = model.generate(**enc, num_return_sequences=group, do_sample=True,
                                  max_new_tokens=max_new, pad_token_id=tokenizer.pad_token_id)
        completions = [tokenizer.decode(s[enc["input_ids"].shape[1]:], skip_special_tokens=True)
                       for s in seqs]
        rewards = torch.tensor([rule_reward(c, answer, mode) for c in completions],
                               dtype=torch.float32, device=ctx.config.device)
        _hfp._report(ctx, "reward", 40, None, None, {"reward": float(rewards.mean().cpu())})
        adv = rewards - rewards.mean()
        if rewards.std(unbiased=False) > 1e-6:
            adv = adv / (rewards.std(unbiased=False) + 1e-6)

        # 以采样序列的 logprob 近似策略梯度（REINFORCE with group baseline）
        logps = []
        for seq in seqs:
            out = model(seq.unsqueeze(0))
            logp = torch.log_softmax(out.logits, dim=-1)
            target = seq.unsqueeze(0)
            lp = logp.gather(-1, target.unsqueeze(-1)).squeeze(-1)
            logps.append(lp[:, enc["input_ids"].shape[1]:].mean())
        logp_tensor = torch.stack(logps)
        loss = -(adv.detach() * logp_tensor).mean()
        return loss, float(rewards.mean().cpu())


register(STRATEGY, "grpo-rule")(GrpoRuleStrategy())
