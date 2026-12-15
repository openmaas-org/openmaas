# AI-MaaS - AI Model as a Service Platform
# Copyright (c) 2026 清如许 <solomonxu@163.com>
# SPDX-License-Identifier: Apache-2.0

"""QAT 单测：伪量化误差界、STE 梯度、配方绑定。"""

from __future__ import annotations

import pytest

from model_trainer.config.recipes import resolve


def test_fake_quant_bounds_and_ste() -> None:
    torch = pytest.importorskip("torch")
    from model_trainer.training.strategies.qat_lora import fake_quant_weight

    w = torch.randn(4, 8)
    wq = fake_quant_weight(w, 8)
    err = (wq - w).abs().max().item()
    scale = w.abs().amax(dim=1, keepdim=True) / 127
    assert err <= float(scale.max()) + 1e-6           # 量化误差不超过一个 scale

    x = w.clone().requires_grad_(True)
    y = fake_quant_weight(x, 8)
    y.sum().backward()
    assert torch.allclose(x.grad, torch.ones_like(x))  # STE：梯度直通


def test_qat_binding() -> None:
    b = resolve("qat-lora")
    assert (b.model_loader, b.dataset_loader, b.strategy) == ("hf", "text", "qat-lora")
