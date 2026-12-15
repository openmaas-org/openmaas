# AI-MaaS - AI Model as a Service Platform
# Copyright (c) 2026 清如许 <solomonxu@163.com>
# SPDX-License-Identifier: Apache-2.0

"""logit 级知识蒸馏策略（KD）。

- 学生：基模 + LoRA（可训练）；教师：外部模型或冻结基模（自蒸馏）；
- 教师来源：`hyperparams.teacher_uri`（s3 前缀）> `teacher_repo`（HF 仓库）> 缺省=基模自蒸馏；
- 损失：`alpha*CE(gt) + (1-alpha)*T^2*KL(student/T || teacher/T)`；
- 产物：LoRA adapter + train_meta.json；指标 loss/perplexity。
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
from model_trainer.training.strategies.hf_peft import HfPeftStrategy, _torch_dtype
from model_trainer.training.types import TrainArtifact

logger = logging.getLogger(__name__)

_hfp = HfPeftStrategy()


def kd_loss(ce_loss: Any, kl_loss: Any, alpha: float, temperature: float) -> Any:
    """组合 KD 损失：alpha*CE + (1-alpha)*T^2*KL。"""
    return alpha * ce_loss + (1.0 - alpha) * (temperature ** 2) * kl_loss


@register(STRATEGY, "distill-logit")
class DistillLogitStrategy:
    """logit 蒸馏（name="distill-logit"）。"""

    name = "distill-logit"

    def train(self, ctx: TrainContext) -> TrainArtifact:
        import torch  # noqa: PLC0415
        import torch.nn.functional as F  # noqa: PLC0415
        from peft import LoraConfig, get_peft_model  # noqa: PLC0415
        from torch.utils.data import DataLoader  # noqa: PLC0415
        from transformers import AutoModelForCausalLM, AutoTokenizer  # noqa: PLC0415

        _hfp._report(ctx, "prepare-data", 2)
        hyper = dict(getattr(ctx.spec, "hyperparams", None) or {})
        alpha = float(hyper.get("alpha", 0.5) or 0.5)
        temperature = float(hyper.get("temperature", 2.0) or 2.0)
        max_len = int(getattr(ctx.config, "max_seq_len", 256) or 256)
        precision = _hfp._effective_precision(ctx)
        dtype = _torch_dtype(torch, precision)

        tokenizer = AutoTokenizer.from_pretrained(ctx.base_src, trust_remote_code=True)
        if tokenizer.pad_token is None:
            tokenizer.pad_token = tokenizer.eos_token
        student = AutoModelForCausalLM.from_pretrained(ctx.base_src, torch_dtype=dtype,
                                                       trust_remote_code=True)
        student.config.use_cache = False
        lora = ctx.config.lora
        try:
            student = get_peft_model(student, LoraConfig(
                r=lora.r, lora_alpha=lora.alpha, lora_dropout=lora.dropout,
                target_modules=list(lora.target_modules), task_type="CAUSAL_LM"))
        except Exception as ex:  # noqa: BLE001 - 目标层不匹配回退 all-linear（如 GPT2）
            logger.warning("[KD] target=%s 不匹配（%s），回退 all-linear", lora.target_modules, ex)
            student = get_peft_model(student, LoraConfig(
                r=lora.r, lora_alpha=lora.alpha, lora_dropout=lora.dropout,
                target_modules="all-linear", task_type="CAUSAL_LM"))
        resume = getattr(ctx, "resume_dir", None)
        if resume:
            restore_peft(student, Path(resume))
            ctx.log(f"从检查点恢复训练：{resume}")
        teacher_src = self._resolve_teacher(ctx, hyper, tokenizer)
        teacher = AutoModelForCausalLM.from_pretrained(teacher_src, torch_dtype=dtype,
                                                        trust_remote_code=True)
        teacher.eval()
        for p in teacher.parameters():
            p.requires_grad_(False)
        device = ctx.config.device
        student.to(device)
        teacher.to(device)
        ctx.log(f"[KD] start samples={len(ctx.texts)} student={ctx.base_src} teacher={teacher_src} "
                f"alpha={alpha} T={temperature}")
        _hfp._report(ctx, "model", 10)

        ds = _TokenDataset(ctx.texts, tokenizer, max_len)
        loader = DataLoader(ds, batch_size=max(1, ctx.config.per_device_batch_size), shuffle=True)
        opt = torch.optim.AdamW([p for p in student.parameters() if p.requires_grad],
                                lr=float(ctx.config.lr))
        state = control_support.load_state_for_ctx(ctx, optimizer=opt)
        loss, ce_mean = self._loop(ctx, torch, F, student, teacher, opt, loader, device, alpha,
                                   temperature, int(state.step or 0))
        _hfp._report(ctx, "save", 85)
        metrics = {"samples": len(ctx.texts), "trainLoss": round(loss, 6),
                   "trainCe": round(ce_mean, 6),
                   "perplexity": round(float(torch.exp(torch.tensor(min(ce_mean, 20.0)))), 4)}
        if not ctx.main_process:
            _hfp._report(ctx, "cleanup", 99)
            return TrainArtifact(uri="", checksum="", size_bytes=0, files=[], metrics={})
        artifact = self._save(ctx, student, metrics)
        ctx.log(f"[KD] done metrics={metrics}")
        return artifact

    def _resolve_teacher(self, ctx: TrainContext, hyper: dict[str, Any], tokenizer: Any) -> str:
        """教师路径：teacher_uri(s3/本地) > teacher_repo(HF) > 基模（自蒸馏）。"""
        uri = str(hyper.get("teacher_uri") or "").strip()
        if uri:
            from maas_runtime.storage import MinioStorage  # noqa: PLC0415

            if uri.startswith("s3://"):
                bucket, prefix = MinioStorage.parse_uri(uri)
                dest = ctx.work / "teacher"
                ctx.storage.download_prefix(bucket, prefix, dest)
                return str(dest)
            return uri
        repo = str(hyper.get("teacher_repo") or "").strip()
        if repo:
            try:
                from transformers import AutoModelForCausalLM  # noqa: PLC0415

                AutoModelForCausalLM.from_pretrained(repo)   # 触发下载/校验（镜像）
                return repo
            except Exception as ex:  # noqa: BLE001 - 教师不可用时回退自蒸馏
                logger.warning("[KD] teacher_repo=%s 不可用（%s），回退自蒸馏", repo, ex)
        return ctx.base_src

    def _loop(self, ctx: TrainContext, torch: Any, F: Any, student: Any, teacher: Any, opt: Any,
              loader: Any, device: str, alpha: float, temperature: float,
              start_step: int = 0) -> tuple[float, float]:
        epochs = max(1, int(ctx.config.epochs))
        ctl = TrainControl.from_ctx(ctx, log=ctx.log)
        total_steps = max(1, len(loader) * epochs)
        reporter = MetricsReporter(getattr(ctx, "progress", None), base=15, span=65)
        def writer(ckpt_dir: Any) -> None:
            control_support.save_state_for_ctx(
                ctx, ckpt_dir, optimizer=opt, step=step, epoch=epoch + 1, strategy=self.name,
                model_save=lambda d: student.save_pretrained(str(d)))
        last, last_ce, step = 0.0, 0.0, 0
        stopped = False
        for epoch in range(epochs):
            student.train()
            total, ce_total, steps = 0.0, 0.0, 0

            for batch in loader:
                if step < start_step:
                    step += 1
                    continue
                batch = {k: v.to(device) for k, v in batch.items()}
                labels = batch["input_ids"].clone()
                s_logits = student(**batch).logits
                with torch.no_grad():
                    t_logits = teacher(**{k: v for k, v in batch.items() if k != "labels"}).logits
                ce = F.cross_entropy(s_logits[:, :-1, :].reshape(-1, s_logits.size(-1)),
                                     labels[:, 1:].reshape(-1), ignore_index=-100)
                kl = F.kl_div(F.log_softmax(s_logits / temperature, dim=-1),
                              F.softmax(t_logits / temperature, dim=-1),
                              reduction="batchmean")
                loss = kd_loss(ce, kl, alpha, temperature)
                opt.zero_grad(set_to_none=True)
                loss.backward()
                opt.step()
                total += float(loss.detach().cpu())
                ce_total += float(ce.detach().cpu())
                steps += 1
                step += 1
                reporter.report(step, total_steps, {
                    "loss": float(loss.detach()), "ceLoss": float(ce.detach()), "epoch": epoch + 1})
                directives = ctl.tick(step=step, epoch=epoch + 1, optimizer=opt)
                if directives.save:
                    ctl.save(writer, step=step, epoch=epoch + 1, reason=directives.reason)
                if directives.stop:
                    stopped = True
                    break
            last = total / max(1, steps)
            last_ce = ce_total / max(1, steps)
            reporter.report(step, total_steps, {
                "loss": round(last, 6), "ceLoss": round(last_ce, 6), "epoch": epoch + 1},
                force=True)
            if stopped:
                break
        reporter.flush()
        return last, last_ce

    def _save(self, ctx: TrainContext, student: Any, metrics: dict[str, Any]) -> TrainArtifact:
        out_dir = ctx.work / "adapter"
        out_dir.mkdir(parents=True, exist_ok=True)
        student.save_pretrained(str(out_dir))
        (out_dir / "train_meta.json").write_text(
            json.dumps({"strategy": self.name, **metrics}, ensure_ascii=False), encoding="utf-8")
        files = sorted(p.relative_to(out_dir).as_posix() for p in out_dir.rglob("*") if p.is_file())
        _hfp._report(ctx, "upload", 92)
        artifact = _hfp._upload(ctx, out_dir, files)
        artifact.metrics.update({"modality": "text", "task": "distillation", **metrics})
        return artifact


class _TokenDataset:
    """文本 → 定长 token 数据集（labels 由 input_ids 复制，模型内做 shift）。"""

    def __init__(self, texts: list[str], tokenizer: Any, max_len: int) -> None:
        self._items = [tokenizer(t, truncation=True, max_length=max_len, padding="max_length",
                                 return_tensors="pt") for t in texts]

    def __len__(self) -> int:
        return len(self._items)

    def __getitem__(self, idx: int) -> dict[str, Any]:
        return {k: v[0] for k, v in self._items[idx].items()}


register(STRATEGY, "distill-logit")(DistillLogitStrategy())
