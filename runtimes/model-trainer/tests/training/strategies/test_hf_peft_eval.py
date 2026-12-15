# AI-MaaS - AI Model as a Service Platform
# Copyright (c) 2026 清如许 <solomonxu@163.com>
# SPDX-License-Identifier: Apache-2.0

"""HF PEFT 策略评估：验证集/测试集分别落 metrics。"""

from __future__ import annotations

from types import SimpleNamespace

from model_trainer.training.strategies.hf_peft import HfPeftStrategy


class _Trainer:
    def evaluate(self, eval_dataset):
        return {"eval_loss": 1.25, "eval_samples": 3, "skip": "x"}


def test_evaluate_updates_split_info():
    ctx = SimpleNamespace(eval_info={})
    strategy = HfPeftStrategy()
    strategy._evaluate(ctx, _Trainer(), "test", object())
    assert ctx.eval_info["test"]["eval_loss"] == 1.25
    assert ctx.eval_info["test"]["eval_samples"] == 3
    assert "skip" not in ctx.eval_info["test"]
