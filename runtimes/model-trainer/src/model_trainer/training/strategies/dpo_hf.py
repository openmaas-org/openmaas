# AI-MaaS - AI Model as a Service Platform
# Copyright (c) 2026 清如许 <solomonxu@163.com>
# SPDX-License-Identifier: Apache-2.0

"""DPO 偏好对齐策略（TRL DPOTrainer + PEFT LoRA）。

- policy = 基模 + LoRA（可训练）；ref = 基模冻结（TRL 经 PEFT 自动禁用 adapter 前向）；
- 数据集：偏好样本 ``{"prompt","chosen","rejected"}``（preference loader）；
- 产物：LoRA adapter + train_meta.json。
"""

from __future__ import annotations

import logging
from typing import Any

from model_trainer.config.registry import STRATEGY, register
from model_trainer.training.contracts import TrainContext
from model_trainer.metrics.report import MetricsReporter
from model_trainer.training.strategies import control_support
from model_trainer.training.strategies.hf_peft import HfPeftStrategy, _torch_dtype
from model_trainer.training.types import TrainArtifact

logger = logging.getLogger(__name__)

_hfp = HfPeftStrategy()

#: DPO 默认 beta（KL 正则强度）
DEFAULT_BETA = 0.1


def _beta(hyper: Any) -> float:
    """从 hyperparams 读取 beta（兼容多种键）。"""
    for key in ("beta", "dpo_beta", "dpoBeta"):
        try:
            val = hyper.get(key) if hasattr(hyper, "get") else None
        except Exception:  # noqa: BLE001
            val = None
        if val not in (None, ""):
            try:
                return float(val)
            except (TypeError, ValueError):
                break
    return DEFAULT_BETA


@register(STRATEGY, "dpo")
class DpoStrategy:
    """DPO 偏好对齐（name="dpo"）。"""

    name = "dpo"

    def train(self, ctx: TrainContext) -> TrainArtifact:
        import torch  # noqa: PLC0415
        from datasets import Dataset  # noqa: PLC0415
        from peft import LoraConfig, get_peft_model  # noqa: PLC0415
        from transformers import AutoModelForCausalLM, AutoTokenizer, TrainingArguments  # noqa: PLC0415
        from trl import DPOTrainer  # noqa: PLC0415

        _hfp._report(ctx, "prepare-data", 2)
        precision = _hfp._effective_precision(ctx)
        hyper = getattr(ctx.spec, "hyperparams", None) or {}
        beta = _beta(hyper)
        ctx.log(f"[DPO] start samples={len(ctx.records)} model={ctx.base_src} "
                f"beta={beta} device={ctx.config.device} precision={precision}")

        tokenizer = AutoTokenizer.from_pretrained(ctx.base_src, trust_remote_code=True)
        if tokenizer.pad_token is None:
            tokenizer.pad_token = tokenizer.eos_token

        dtype = _torch_dtype(torch, precision)
        model = AutoModelForCausalLM.from_pretrained(
            ctx.base_src, torch_dtype=dtype, trust_remote_code=True)
        model.config.use_cache = False

        lora = ctx.config.lora
        peft_config = LoraConfig(
            r=lora.r, lora_alpha=lora.alpha, lora_dropout=lora.dropout,
            target_modules=list(lora.target_modules), bias="none", task_type="CAUSAL_LM")
        try:
            model = get_peft_model(model, peft_config)
        except Exception as ex:  # noqa: BLE001 - 目标模块不匹配时回退 all-linear
            logger.warning("[DPO] target_modules=%s 不匹配（%s），回退 all-linear",
                           lora.target_modules, ex)
            peft_config = LoraConfig(
                r=lora.r, lora_alpha=lora.alpha, lora_dropout=lora.dropout,
                target_modules="all-linear", bias="none", task_type="CAUSAL_LM")
            model = get_peft_model(model, peft_config)
        if hasattr(model, "enable_input_require_grads"):
            model.enable_input_require_grads()
        _hfp._report(ctx, "model", 7)

        max_len = int(getattr(ctx.config, "max_seq_len", 1024) or 1024)
        rows = [{"prompt": r.get("prompt", ""), "chosen": r.get("chosen", ""),
                 "rejected": r.get("rejected", "")} for r in ctx.records]
        dataset = Dataset.from_list(rows)
        _hfp._report(ctx, "tokenize", 10)

        common = dict(
            output_dir=str(ctx.work / "ckpt"),
            per_device_train_batch_size=max(1, ctx.config.per_device_batch_size),
            gradient_accumulation_steps=max(1, ctx.config.grad_accum_steps),
            num_train_epochs=max(1, int(ctx.config.epochs)),
            learning_rate=float(ctx.config.lr),
            logging_steps=1,
            save_strategy=("steps" if ctx.checkpoint.every_steps > 0
                           else "epoch" if ctx.checkpoint.every_epochs > 0 else "no"),
            save_steps=(ctx.checkpoint.every_steps if ctx.checkpoint.every_steps > 0 else 500),
            save_total_limit=ctx.checkpoint.keep,
            report_to=[],
            remove_unused_columns=False,
            bf16=(precision == "bf16"),
            fp16=(precision == "fp16"),
        )
        holder: dict[str, Any] = {}
        reporter = MetricsReporter(getattr(ctx, "progress", None), base=15, span=70)
        trainer = self._build_trainer(DPOTrainer, model, common, dataset, tokenizer,
                                      beta, max_len, TrainingArguments)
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

        adapter_dir = ctx.work / "adapter"
        model.save_pretrained(str(adapter_dir))
        import json  # noqa: PLC0415

        (adapter_dir / "train_meta.json").write_text(
            json.dumps({"strategy": self.name, "samples": len(rows), "beta": beta},
                       ensure_ascii=False),
            encoding="utf-8")
        files = sorted(p.relative_to(adapter_dir).as_posix()
                       for p in adapter_dir.rglob("*") if p.is_file())
        _hfp._report(ctx, "upload", 92)
        artifact = _hfp._upload(ctx, adapter_dir, files)
        artifact.metrics.update({"modality": "text", "task": "preference-alignment",
                                 "method": "dpo", "beta": beta})
        ctx.log(f"[DPO] done files={files}")
        return artifact

    def _build_trainer(self, DPO_trainer: Any, model: Any, common: dict[str, Any], dataset: Any,
                       tokenizer: Any, beta: float, max_len: int, training_arguments: Any) -> Any:
        """构造 DPOTrainer：优先 trl.DPOConfig（新版本必需），否则回退 TrainingArguments。"""
        args: Any
        try:
            from trl import DPOConfig  # noqa: PLC0415

            args = DPOConfig(beta=beta, max_length=max_len, max_prompt_length=max_len, **common)
        except Exception:  # noqa: BLE001 - 旧版 TRL 无 DPOConfig
            args = training_arguments(**common)
        kwargs: dict[str, Any] = {"model": model, "ref_model": None, "args": args,
                                  "train_dataset": dataset}
        try:
            return DPO_trainer(tokenizer=tokenizer, **kwargs)
        except TypeError:
            return DPO_trainer(processing_class=tokenizer, **kwargs)


register(STRATEGY, "dpo")(DpoStrategy())
