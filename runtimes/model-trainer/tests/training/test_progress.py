# AI-MaaS - AI Model as a Service Platform
# Copyright (c) 2026 清如许 <solomonxu@163.com>
# SPDX-License-Identifier: Apache-2.0

"""全流程进度权重单测（准备 10% + 训练 70% + 后续 20%）。"""

from __future__ import annotations

from model_trainer.training.runner import _train_percent


def test_train_percent_mapping() -> None:
    assert _train_percent(0, 10) == 10
    assert _train_percent(5, 10) == 45
    assert _train_percent(10, 10) == 80
    assert _train_percent(1, 0) == 10
    assert _train_percent(20, 10) == 80
