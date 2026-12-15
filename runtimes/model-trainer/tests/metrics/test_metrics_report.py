# AI-MaaS - AI Model as a Service Platform
# Copyright (c) 2026 清如许 <solomonxu@163.com>
# SPDX-License-Identifier: Apache-2.0

"""指标上报：节流、最后一帧、LLaMA-Factory 日志解析。"""

from __future__ import annotations

from pathlib import Path

from model_trainer.jobs.llamafactory import _parse_trainer_metrics
from model_trainer.metrics.report import MetricsReporter, extract_hf_metrics


def test_extract_hf_metrics() -> None:
    out = extract_hf_metrics({"loss": 0.5, "learning_rate": 1e-4,
                              "grad_norm": 0.2, "epoch": 1.2})
    assert out == {"loss": 0.5, "learningRate": 1e-4, "gradNorm": 0.2, "epoch": 1.2}


def test_reporter_throttle_and_flush() -> None:
    calls: list[tuple[int, int, dict]] = []

    def progress(phase: str, percent: int, step: int, total: int, metrics: dict) -> None:
        calls.append((step, percent, metrics))

    reporter = MetricsReporter(progress, base=10, span=80, min_interval=10)
    reporter.report(1, 10, {"loss": 1.0})
    reporter.report(2, 10, {"loss": 0.9})   # 时间节流
    reporter.report(2, 10, {"loss": 0.9}, force=True)
    reporter.flush()
    assert calls[0][0] == 1
    assert calls[-1][0] == 2
    assert len(calls) >= 2


def test_parse_llamafactory_metrics() -> None:
    state = {"step": 0, "total": 0}
    assert _parse_trainer_metrics("  6%|▌         | 9/150 [00:06<01:29, 1.58it/s]", state) is None
    assert state == {"step": 9, "total": 150}
    metrics = _parse_trainer_metrics(
        "{'loss': 0.3797, 'grad_norm': 0.12, 'learning_rate': 0.0002, 'epoch': 0.18}", state)
    assert metrics is not None
    assert metrics["loss"] == 0.3797
    assert metrics["learningRate"] == 0.0002
    assert metrics["gradNorm"] == 0.12
    assert metrics["epoch"] == 0.18


def test_strategies_wired_to_metrics_reporter() -> None:
    root = Path(__file__).resolve().parents[2] / "src" / "model_trainer" / "training" / "strategies"
    names = ("hf_peft", "qat_lora", "clip_contrastive", "distill_logit", "tts_lora",
             "colbert_late_interaction", "diffusers_lora", "grpo_rule",
             "tabular_train", "patchtst_train", "video_class", "dpo_hf", "vit_lora")
    for name in names:
        code = (root / f"{name}.py").read_text(encoding="utf-8")
        assert "MetricsReporter" in code, name
    model_root = root.parents[1]
    for name in ("jobs/llamafactory", "jobs/unsloth"):
        code = (model_root / f"{name}.py").read_text(encoding="utf-8")
        assert "MetricsReporter" in code, name
