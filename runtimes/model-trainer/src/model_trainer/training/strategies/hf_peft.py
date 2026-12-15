# AI-MaaS - AI Model as a Service Platform
# Copyright (c) 2026 清如许 <solomonxu@163.com>
# SPDX-License-Identifier: Apache-2.0

"""HF + PEFT（LoRA）训练策略。

从 LoRATrainer 抽取：给定已就绪的基模与文本，执行 LoRA 微调、检查点、产物上传。
"""

from __future__ import annotations

import json
import logging
import time
from pathlib import Path
from typing import Any

from maas_runtime.storage import MinioStorage, sha256_of_file
from model_trainer.training.checkpoint import prune_checkpoints, resolve_resume, upload_checkpoint
from model_trainer.config.registry import STRATEGY, register
from model_trainer.training.control import TrainControl  # noqa: F401 - 共享控制内核
from model_trainer.training.control import (  # noqa: F401 - 兼容既有单测导出
    freeze_requested,
    read_lr_override,
    save_exit_requested,
)
from model_trainer.training.contracts import TrainContext
from model_trainer.training.types import TrainArtifact
from model_trainer.metrics.report import MetricsReporter, extract_hf_metrics
from model_trainer.training.strategies import control_support

logger = logging.getLogger(__name__)

# 全流程进度权重：准备 10% + 训练 70% + 后续 20%
_TRAIN_BASE = 10
_TRAIN_SPAN = 70


def _precision_flags(precision: str) -> dict[str, bool]:
    return {"bf16": precision == "bf16", "fp16": precision == "fp16"}


def _train_percent(step: int, total: int) -> int:
    """训练 step → 全流程百分比（10%~80%）。"""
    if total <= 0:
        return _TRAIN_BASE
    ratio = min(max(step / total, 0.0), 1.0)
    return int(_TRAIN_BASE + _TRAIN_SPAN * ratio)


def _torch_dtype(torch: Any, precision: str) -> Any:
    return {"bf16": torch.bfloat16, "fp16": torch.float16, "fp32": torch.float32}.get(
        precision, torch.float32)


def apply_lr_override(trainer: Any, lr: float) -> bool:
    """兼容导出：委托共享控制适配层。"""
    return control_support.apply_hf_lr(trainer, lr)


class HfPeftStrategy:
    """内置 HF+PEFT LoRA 策略（name="hf-peft"）。"""

    name = "hf-peft"

    # ---- 编排入口 ----
    def train(self, ctx: TrainContext) -> TrainArtifact:
        import torch  # noqa: PLC0415
        from datasets import Dataset  # noqa: PLC0415
        from peft import LoraConfig, get_peft_model  # noqa: PLC0415
        from transformers import (  # noqa: PLC0415
            AutoModelForCausalLM,
            AutoTokenizer,
            DataCollatorForSeq2Seq,
            Trainer,
            TrainingArguments,
        )

        self._report(ctx, "prepare-data", 2)
        precision = self._effective_precision(ctx)
        logger.info("[TRAINER LORA] base=%s samples=%d device=%s precision=%s",
                    ctx.base_src, len(ctx.texts), ctx.config.device, precision)

        tokenizer = AutoTokenizer.from_pretrained(ctx.base_src, trust_remote_code=True)
        if tokenizer.pad_token is None:
            tokenizer.pad_token = tokenizer.eos_token
        self._report(ctx, "tokenize", 5)

        dtype = _torch_dtype(torch, precision)
        model = AutoModelForCausalLM.from_pretrained(
            ctx.base_src, torch_dtype=dtype, trust_remote_code=True)
        model.config.use_cache = False
        self._report(ctx, "model", 7)

        lora = ctx.config.lora
        try:
            peft_config = LoraConfig(
                r=lora.r, lora_alpha=lora.alpha, lora_dropout=lora.dropout,
                target_modules=list(lora.target_modules), bias="none", task_type="CAUSAL_LM")
            model = get_peft_model(model, peft_config)
        except Exception as ex:  # noqa: BLE001 - 目标模块与模型不匹配时回退
            logger.warning("[TRAINER LORA] target_modules=%s 不匹配（%s），回退 all-linear",
                           lora.target_modules, ex)
            peft_config = LoraConfig(
                r=lora.r, lora_alpha=lora.alpha, lora_dropout=lora.dropout,
                target_modules="all-linear", bias="none", task_type="CAUSAL_LM")
            model = get_peft_model(model, peft_config)
        if hasattr(model, "enable_input_require_grads"):   # 梯度检查点 + PEFT：输入需 requires_grad
            model.enable_input_require_grads()
        model.to(ctx.config.device)
        model.print_trainable_parameters()
        self._report(ctx, "lora", 8)
        ctx.log(f"LoRA 注入完成 r={lora.r} alpha={lora.alpha} modules={peft_config.target_modules}")

        tokenized = Dataset.from_list([
            self._encode_example(tokenizer, str(rec.get("text", "")), rec,
                                 ctx.config.max_seq_len)
            for rec in (ctx.records or [{"text": t} for t in ctx.texts])
        ])
        eval_tokenized = None
        if ctx.eval_texts:
            eval_tokenized = Dataset.from_list([
                self._encode_example(tokenizer, t, None, ctx.config.max_seq_len)
                for t in ctx.eval_texts
            ])
        test_tokenized = None
        if ctx.test_texts:
            test_tokenized = Dataset.from_list([
                self._encode_example(tokenizer, t, None, ctx.config.max_seq_len)
                for t in ctx.test_texts
            ])
        self._report(ctx, "tokenize", 10)
        ctx.log(f"Tokenize 完成 samples={len(tokenized)} maxSeqLen={ctx.config.max_seq_len}")
        ctx.eval_dataset = eval_tokenized
        ctx.test_dataset = test_tokenized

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
            gradient_checkpointing=ctx.config.device != "cpu",
            lr_scheduler_type=("constant" if ctx.deepspeed else "linear"),
            warmup_steps=(1 if ctx.deepspeed else 0),
            dataloader_num_workers=0,
            remove_unused_columns=False,
            use_cpu=ctx.config.device == "cpu",
            **_precision_flags(precision),
            **({"deepspeed": ctx.deepspeed} if ctx.deepspeed else {}),
        )

        holder: dict[str, Any] = {}
        callback = self._build_callback(ctx, holder)
        trainer = Trainer(
            model=model, args=args, train_dataset=tokenized, eval_dataset=eval_tokenized,
            data_collator=DataCollatorForSeq2Seq(tokenizer=tokenizer, padding=True),
            callbacks=[callback],
        )
        holder["trainer"] = trainer

        ctx.bucket, ctx.base_prefix = MinioStorage.parse_uri(ctx.spec.outputUri)
        resume_dir = resolve_resume(ctx.storage, ctx.bucket, ctx.base_prefix,
                                    getattr(ctx.spec, "resumeFrom", None), ctx.work / "resume") \
            if (getattr(ctx.spec, "resumeFrom", None) or ctx.checkpoint.enabled) else None
        if resume_dir is not None:
            ctx.log(f"从检查点恢复训练：{resume_dir}")
        try:
            result = trainer.train(
                resume_from_checkpoint=str(resume_dir) if resume_dir else None)
        except Exception as ex:  # noqa: BLE001 - 跨设备/状态不兼容时降级
            if resume_dir is None:
                raise
            logger.warning("[TRAINER CKPT] 恢复失败（%s），降级为仅恢复模型权重", ex)
            ctx.log(f"检查点恢复失败，降级为仅恢复模型权重：{ex}")
            try:
                from peft import PeftModel  # noqa: PLC0415

                model = PeftModel.from_pretrained(model, str(resume_dir), is_trainable=True)
                trainer.model = model
            except Exception as ex2:  # noqa: BLE001
                logger.warning("[TRAINER CKPT] 权重降级加载失败：%s", ex2)
            result = trainer.train()
        self._report(ctx, "save", 82)
        if ctx.cancel is not None and ctx.cancel.is_set():
            step = int(getattr(trainer.state, "global_step", 0) or 0)
            ctx.log(f"收到停止信号：完成当前 step 后保存检查点 step={step}")
            self._save_checkpoint(ctx, trainer, step,
                                  float(getattr(trainer.state, "epoch", 0) or 0))
        ctx.log("训练结束，保存适配器…")

        if not ctx.main_process:   # 分布式：仅 rank0 保存/上传，避免多节点写冲突
            self._report(ctx, "cleanup", 99)
            return TrainArtifact(uri="", checksum="", size_bytes=0, files=[],
                                 metrics=getattr(result, "metrics", {}) or {})

        adapter_dir = ctx.work / "adapter"
        model.save_pretrained(str(adapter_dir))
        self._normalize_adapter_base(ctx, adapter_dir)
        self._write_state(ctx, trainer, result)
        files = sorted(p.name for p in adapter_dir.iterdir() if p.is_file())
        files = files + ["trainer_state.json", "training_metrics.jsonl"]
        self._report(ctx, "save", 88)

        self._report(ctx, "upload", 92)
        artifact = self._upload(ctx, adapter_dir, files)
        ctx.log(f"产物上传完成 uri={artifact.uri} sizeBytes={artifact.size_bytes}")
        self._report(ctx, "cleanup", 99)
        return artifact

    # ---- 内部 ----
    @staticmethod
    def _encode_example(tokenizer: Any, text: str, record: dict[str, Any] | None,
                        max_len: int) -> dict[str, list[int]]:
        """Alpaca SFT 编码：prompt 位置 label=-100，只训练 response。"""
        instruction = str((record or {}).get("instruction") or "").strip()
        input_text = str((record or {}).get("input") or "").strip()
        output = str((record or {}).get("output") or "").strip()
        if instruction and output:
            prompt = f"### Instruction:\n{instruction}\n"
            if input_text:
                prompt += f"### Input:\n{input_text}\n"
            prompt += "### Response:\n"
            response = output
        else:
            prompt = ""
            response = text
        prompt_ids = tokenizer(prompt, add_special_tokens=False)["input_ids"]
        eos = tokenizer.eos_token or ""
        response_ids = tokenizer(response + eos, add_special_tokens=False)["input_ids"]
        prompt_ids = prompt_ids[:max(0, max_len - 1)]
        response_ids = response_ids[:max(1, max_len - len(prompt_ids))]
        ids = (prompt_ids + response_ids)[:max_len]
        labels = [-100] * len(prompt_ids) + response_ids
        labels = labels[:len(ids)]
        return {"input_ids": ids, "attention_mask": [1] * len(ids), "labels": labels}

    @staticmethod
    def _normalize_adapter_base(ctx: TrainContext, adapter_dir: Path) -> None:
        """把临时训练路径改写为平台可移植的基模 URI。"""
        config_path = adapter_dir / "adapter_config.json"
        if not config_path.exists():
            return
        try:
            config = json.loads(config_path.read_text(encoding="utf-8"))
            base_uri = getattr(ctx.spec, "baseModelUri", None)
            if base_uri:
                config["base_model_name_or_path"] = base_uri
                config_path.write_text(json.dumps(config, ensure_ascii=False, indent=2), encoding="utf-8")
        except Exception as ex:  # noqa: BLE001 - 元数据修写失败不阻断训练
            logger.warning("[TRAINER LORA] normalize adapter base failed: %s", ex)

    def _report(self, ctx: TrainContext, phase: str, percent: int,
                step: int | None = None, total: int | None = None,
                metrics: dict[str, Any] | None = None) -> None:
        if ctx.progress is None:
            return
        try:
            ctx.progress(phase, int(percent), step, total, metrics)
        except Exception as ex:  # noqa: BLE001 - 进度上报失败不阻断训练
            logger.warning("[TRAINER LORA] progress report failed phase=%s: %s", phase, ex)

    def _effective_precision(self, ctx: TrainContext) -> str:
        """CPU 不支持 bf16/fp16 混合精度，强制 fp32。"""
        precision = ctx.config.precision
        if ctx.config.device == "cpu" and precision in ("bf16", "fp16"):
            logger.warning("[TRAINER LORA] CPU 不支持 %s，改用 fp32", precision)
            return "fp32"
        return precision

    def _save_checkpoint(self, ctx: TrainContext, trainer: Any, step: int, epoch: float) -> None:
        """保存并上传一次检查点（优雅退出/手动保存用）。"""
        if not ctx.main_process or not ctx.base_prefix:
            return
        ckpt_dir = Path(trainer.args.output_dir) / f"checkpoint-{step}"
        try:
            trainer.save_model(str(ckpt_dir))
            trainer.save_state()
            upload_checkpoint(ctx.storage, ctx.bucket, ctx.base_prefix, ckpt_dir,
                              step, device=ctx.config.device, epoch=epoch)
            prune_checkpoints(ctx.storage, ctx.bucket, ctx.base_prefix, ctx.checkpoint.keep)
            ctx.log(f"已保存检查点 step={step}")
        except Exception as ex:  # noqa: BLE001 - 保存失败不阻断退出
            logger.warning("[TRAINER CKPT] save failed step=%s: %s", step, ex)

    def _build_callback(self, ctx: TrainContext, holder: dict[str, Any]) -> Any:
        from transformers import TrainerCallback  # noqa: PLC0415

        strat = self

        ctl = TrainControl.from_ctx(ctx)
        reporter = MetricsReporter(getattr(ctx, "progress", None), base=_TRAIN_BASE, span=_TRAIN_SPAN)

        class _Progress(TrainerCallback):
            def on_step_end(self, args: Any, state: Any, control: Any, **kw: Any) -> None:
                # 就地冻结 / 动态 lr / 取消 / 保存：统一由共享控制适配层裁决
                control_support.apply_hf_step(
                    ctl, control,
                    step=int(state.global_step or 0),
                    epoch=float(state.epoch or 0),
                    trainer=holder.get("trainer"))

            def on_log(self, args: Any, state: Any, control: Any, logs: dict | None = None, **kw: Any) -> None:
                total = int(state.max_steps or 0)
                step = int(state.global_step or 0)
                metrics = extract_hf_metrics(logs)
                if metrics:
                    reporter.report(step, total, metrics)
                if step == 1 or step % 10 == 0:
                    ctx.log(f"step {step}/{total} loss={metrics.get('loss')} lr={metrics.get('learningRate')}")

            def on_save(self, args: Any, state: Any, control: Any, **kw: Any) -> None:
                control_support.upload_trainer_checkpoint(
                    ctx, args.output_dir,
                    step=int(state.global_step or 0),
                    epoch=float(state.epoch or 0), log=ctx.log)

        return _Progress()

    def _write_state(self, ctx: TrainContext, trainer: Any, result: Any) -> None:
        state = trainer.state
        (ctx.work / "trainer_state.json").write_text(
            json.dumps(getattr(state, "log_history", []), ensure_ascii=False, indent=2),
            encoding="utf-8")
        history = getattr(state, "log_history", []) or []
        with open(ctx.work / "training_metrics.jsonl", "w", encoding="utf-8") as handle:
            for entry in history:
                handle.write(json.dumps(entry, ensure_ascii=False) + "\n")
        logger.info("[TRAINER LORA] training done metrics=%s", getattr(result, "metrics", {}))
        if ctx.eval_dataset is not None and ctx.main_process:
            self._evaluate(ctx, trainer, "validation", ctx.eval_dataset)
        if ctx.test_dataset is not None and ctx.main_process:
            self._evaluate(ctx, trainer, "test", ctx.test_dataset)

    def _evaluate(self, ctx: TrainContext, trainer: Any, split: str, dataset: Any) -> None:
        """执行验证/测试集评估，失败不阻断训练产物。"""
        try:
            ev = trainer.evaluate(eval_dataset=dataset)
            ctx.eval_info.setdefault(split, {}).update(
                {k: v for k, v in ev.items() if isinstance(v, (int, float))})
            logger.info("[TRAINER LORA] %s eval=%s", split, ev)
        except Exception as ex:  # noqa: BLE001
            logger.warning("[TRAINER LORA] %s 评估失败：%s", split, ex)

    def _upload(self, ctx: TrainContext, adapter_dir: Path, files: list[str]) -> TrainArtifact:
        bucket, prefix = MinioStorage.parse_uri(ctx.spec.outputUri)
        ctx.storage.ensure_bucket(bucket)
        total = 0
        for name in files:
            src = adapter_dir / name if (adapter_dir / name).exists() else ctx.work / name
            object_key = f"{prefix.rstrip('/')}/{name}"
            ctx.storage.upload(bucket, object_key, src)
            total += src.stat().st_size
        primary = adapter_dir / "adapter_model.safetensors"
        checksum = sha256_of_file(primary) if primary.exists() else ""
        peak_vram_mb = 0
        try:
            import torch  # noqa: PLC0415 - 仅 GPU 训练时可用
            if torch.cuda.is_available():
                peak_vram_mb = round(torch.cuda.max_memory_allocated() / 1024 ** 2, 1)
        except Exception:  # noqa: BLE001
            peak_vram_mb = 0
        metrics = {
            "dryRun": False,
            "mode": ctx.config.mode,
            "precision": ctx.config.precision,
            "files": files,
            "trainRuntime": "transformers+peft",
            "sampling": ctx.sampling_info,
            "evaluation": ctx.eval_info or None,
            "peakVramMb": peak_vram_mb,
        }
        return TrainArtifact(
            uri=ctx.spec.outputUri.rstrip("/") + "/", checksum=checksum,
            size_bytes=total, files=files, metrics=metrics)


register(STRATEGY, "hf-peft")(HfPeftStrategy())
