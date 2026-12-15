# AI-MaaS - AI Model as a Service Platform
# Copyright (c) 2026 清如许 <solomonxu@163.com>
# SPDX-License-Identifier: Apache-2.0

"""ALOHA rollout 评估：配方绑定与统计函数。"""

from __future__ import annotations

from model_trainer.config.recipes import resolve
from model_trainer.training.strategies.robot_rollout_eval import (
    percentile,
    wilson_interval,
)


def test_binding():
    b = resolve("robot-rollout-eval")
    assert (b.model_loader, b.dataset_loader, b.strategy) == (
        "robot-scratch", "robot-eval", "robot-rollout-eval")


def test_wilson_interval():
    low, high = wilson_interval(25, 50)
    assert 0.0 <= low < 0.5 < high <= 1.0
    assert wilson_interval(0, 50)[0] == 0.0
    assert wilson_interval(50, 50)[1] == 1.0
    assert wilson_interval(0, 0) == [0.0, 0.0]


def test_percentile():
    assert percentile([1.0, 2.0, 3.0], 0.5) == 2.0
    assert percentile([1.0, 2.0, 3.0], 0.95) == 2.9
    assert percentile([], 0.5) == 0.0
