# AI-MaaS - AI Model as a Service Platform
# Copyright (c) 2026 清如许 <solomonxu@163.com>
# SPDX-License-Identifier: Apache-2.0

"""logit-KD 单测：损失组合、配方绑定。"""

from __future__ import annotations

from model_trainer.config.recipes import resolve
from model_trainer.training.strategies.distill_logit import kd_loss


def test_kd_loss_combines() -> None:
    ce, kl = 2.0, 1.0
    assert kd_loss(ce, kl, alpha=1.0, temperature=2.0) == 2.0
    assert kd_loss(ce, kl, alpha=0.0, temperature=2.0) == 4.0     # T^2 * kl
    assert kd_loss(ce, kl, alpha=0.5, temperature=1.0) == 1.5


def test_distill_logit_binding() -> None:
    b = resolve("distill-logit")
    assert (b.model_loader, b.dataset_loader, b.strategy) == ("hf", "text", "distill-logit")
