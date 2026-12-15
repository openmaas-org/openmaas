# AI-MaaS - AI Model as a Service Platform
# Copyright (c) 2026 清如许 <solomonxu@163.com>
# SPDX-License-Identifier: Apache-2.0

"""任务评估策略（C5）：按任务类型加载模型、推理并计算指标。

- `eval-task`：文本任务——分类（accuracy/F1）或文本生成（exact-match/ROUGE-L）；
- `eval-asr`：语音识别（WER/CER），复用 Whisper 处理器。

指标计算见 :mod:`model_trainer.metrics.evaluation`；结果经 log 事件与产物 `metrics.json` 上报。
"""

from __future__ import annotations

import json
import logging
import os

import numpy as np
from pathlib import Path
from typing import Any

from maas_runtime.storage import MinioStorage
from model_trainer.metrics import evaluation as M
from model_trainer.config.registry import STRATEGY, register
from model_trainer.training.contracts import TrainContext
from model_trainer.training.types import TrainArtifact

logger = logging.getLogger(__name__)


def _text(record: dict[str, Any]) -> str:
    return str(record.get("text") or record.get("prompt") or "")


def _trim_audio(audio: Any, sr: int) -> Any:
    """音频时长上限（默认 30s），避免超长输入导致生成期峰值内存。"""
    limit = float(os.environ.get("MAAS_ASR_MAX_SECONDS", "30"))
    if limit > 0 and sr and len(audio) > limit * sr:
        return audio[: int(limit * sr)]
    return audio


def _reference(record: dict[str, Any]) -> str:
    return str(record.get("reference") or record.get("label") or record.get("text") or "")


def compute_metrics(task: str, preds: list[Any], refs: list[Any]) -> dict[str, float]:
    """按任务计算指标（纯函数，便于单测）。"""
    if task == "classification":
        return {"accuracy": M.accuracy(preds, refs), "f1": M.f1_macro(preds, refs)}
    if task == "automatic-speech-recognition":
        return {"wer": M.wer([str(r) for r in refs], [str(p) for p in preds]),
                "cer": M.cer([str(r) for r in refs], [str(p) for p in preds])}
    return {"exactMatch": M.exact_match([str(p) for p in preds], [str(r) for r in refs]),
            "rougeL": M.rouge_l([str(p) for p in preds], [str(r) for r in refs])}


class EvalTaskStrategy:
    """文本任务评估（分类/文本生成）。"""

    name = "eval-task"
    task_override: str | None = None

    def train(self, ctx: TrainContext) -> TrainArtifact:
        import torch  # noqa: PLC0415
        from transformers import AutoConfig, AutoModelForSequenceClassification, AutoTokenizer  # noqa: PLC0415

        torch.set_num_threads(int(os.environ.get("MAAS_EVAL_THREADS", "2")))  # 限制线程，抑制内存/争用峰值
        ctx.log(f"[EVAL] start task=text samples={len(ctx.records)} model={ctx.base_src}")
        cfg = AutoConfig.from_pretrained(ctx.base_src)
        archs = " ".join(getattr(cfg, "architectures", []) or [])
        task = self.task_override or os.environ.get("MAAS_EVAL_TASK") or (
            "classification" if "SequenceClassification" in archs else "text-generation")
        ctx.log(f"[EVAL] task={task} samples={len(ctx.records)} archs={archs or '-'}")

        if task == "classification":
            preds, refs = self._classify(ctx, AutoTokenizer, AutoModelForSequenceClassification, torch)
        else:
            preds, refs = self._generate(ctx, torch)
        result = compute_metrics(task, preds, refs)
        ctx.log(f"[EVAL] metrics {json.dumps(result, ensure_ascii=False)}")
        self._report(ctx, task, result, len(preds))
        return self._artifact(ctx, task, result)

    # ---- 具体任务 ----
    def _classify(self, ctx: TrainContext, tokenizer_cls: Any, model_cls: Any, torch: Any):  # noqa: ANN001
        tokenizer = tokenizer_cls.from_pretrained(ctx.base_src)
        model = model_cls.from_pretrained(ctx.base_src)
        model.to(ctx.config.device).eval()
        preds, refs = [], []
        total = max(1, len(ctx.records))
        with torch.inference_mode():
            for idx, rec in enumerate(ctx.records, 1):
                enc = tokenizer(_text(rec), return_tensors="pt", truncation=True,
                                max_length=ctx.config.max_seq_len or 512)
                enc = {k: v.to(ctx.config.device) for k, v in enc.items()}
                logits = model(**enc).logits
                preds.append(int(logits.argmax(-1).item()))
                label = rec.get("label")
                refs.append(int(label) if label is not None else -1)
                self._tick(ctx, idx, total)
                del enc, logits
        return preds, refs

    def _generate(self, ctx: TrainContext, torch: Any):
        from transformers import AutoModelForCausalLM, AutoTokenizer  # noqa: PLC0415

        tokenizer = AutoTokenizer.from_pretrained(ctx.base_src)
        model = AutoModelForCausalLM.from_pretrained(ctx.base_src)
        model.to(ctx.config.device).eval()
        limit = int(os.environ.get("MAAS_EVAL_GEN_SAMPLES", "16"))
        max_new = int(os.environ.get("MAAS_EVAL_MAX_NEW_TOKENS", "128"))
        recs = ctx.records[:limit]   # 生成类评估限量，避免过长
        preds, refs = [], []
        with torch.inference_mode():
            for idx, rec in enumerate(recs, 1):
                enc = tokenizer(_text(rec), return_tensors="pt", truncation=True,
                                max_length=ctx.config.max_seq_len or 512).to(ctx.config.device)
                out = model.generate(**enc, max_new_tokens=max_new, num_beams=1, do_sample=False)
                preds.append(tokenizer.decode(out[0][enc["input_ids"].shape[1]:], skip_special_tokens=True))
                refs.append(_reference(rec))
                self._tick(ctx, idx, len(recs))
                del enc, out
        return preds, refs

    # ---- 上报与产物 ----
    def _tick(self, ctx: TrainContext, idx: int, total: int) -> None:
        """逐样本进度（可见、避免长静默）。"""
        if ctx.progress is not None:
            try:
                ctx.progress("eval", int(idx * 100 / max(1, total)), idx, total, None)
            except Exception:  # noqa: BLE001
                pass

    def _report(self, ctx: TrainContext, task: str, result: dict[str, float], n: int) -> None:
        if ctx.progress is not None:
            try:
                ctx.progress("eval", 100, None, None, {"task": task, "samples": n, **result})
            except Exception as ex:  # noqa: BLE001
                logger.warning("[EVAL] progress report failed: %s", ex)

    def _artifact(self, ctx: TrainContext, task: str, result: dict[str, float]) -> TrainArtifact:
        bucket, prefix = MinioStorage.parse_uri(ctx.spec.outputUri)
        ctx.storage.ensure_bucket(bucket)
        blob = json.dumps({"task": task, "metrics": result}, ensure_ascii=False).encode("utf-8")
        try:
            ctx.storage.put_bytes(bucket, f"{prefix.rstrip('/')}/metrics.json", blob)
        except Exception as ex:  # noqa: BLE001 - 上传失败不阻断
            logger.warning("[EVAL] upload metrics failed: %s", ex)
        return TrainArtifact(uri=ctx.spec.outputUri.rstrip("/") + "/", checksum="",
                             size_bytes=len(blob), files=["metrics.json"],
                             metrics={"task": task, "evaluation": result})


@register(STRATEGY, "eval-task")
class EvalTextStrategy(EvalTaskStrategy):
    """文本任务评估注册实例。"""

    name = "eval-task"


@register(STRATEGY, "eval-asr")
class EvalAsrStrategy(EvalTaskStrategy):
    """语音识别评估（WER/CER）。"""

    name = "eval-asr"
    task_override = "automatic-speech-recognition"

    def train(self, ctx: TrainContext) -> TrainArtifact:
        import torch  # noqa: PLC0415
        from transformers import WhisperForConditionalGeneration, WhisperProcessor  # noqa: PLC0415

        torch.set_num_threads(int(os.environ.get("MAAS_EVAL_THREADS", "2")))  # 限制线程，抑制内存峰值
        ctx.log(f"[EVAL] start task=asr samples={len(ctx.records)} model={ctx.base_src}")
        processor = WhisperProcessor.from_pretrained(ctx.base_src)
        model = WhisperForConditionalGeneration.from_pretrained(ctx.base_src)
        model.to(ctx.config.device).eval()
        import soundfile as sf  # noqa: PLC0415

        sr_target = int(getattr(processor.feature_extractor, "sampling_rate", 16000) or 16000)
        max_new = int(os.environ.get("MAAS_EVAL_MAX_NEW_TOKENS", "128"))
        preds, refs = [], []
        total = max(1, len(ctx.records))
        with torch.inference_mode():
            for idx, rec in enumerate(ctx.records, 1):
                audio, sr = sf.read(rec["audio_path"])
                if sr != sr_target:
                    import librosa  # noqa: PLC0415

                    audio = librosa.resample(np.asarray(audio, dtype="float32"),
                                             orig_sr=sr, target_sr=sr_target)
                audio = _trim_audio(audio, sr_target)
                feats = processor.feature_extractor(audio, sampling_rate=sr_target,
                                                    return_tensors="pt").input_features.to(ctx.config.device)
                ids = model.generate(feats, max_new_tokens=max_new, num_beams=1)
                preds.append(processor.batch_decode(ids, skip_special_tokens=True)[0])
                refs.append(rec.get("text", ""))
                self._tick(ctx, idx, total)
                del audio, feats, ids   # 逐样本释放，避免常驻累积
        task = "automatic-speech-recognition"
        result = compute_metrics(task, preds, refs)
        ctx.log(f"[EVAL] task={task} metrics {json.dumps(result, ensure_ascii=False)}")
        self._report(ctx, task, result, len(preds))
        return self._artifact(ctx, task, result)


register(STRATEGY, "eval-task")(EvalTextStrategy())
register(STRATEGY, "eval-asr")(EvalAsrStrategy())
