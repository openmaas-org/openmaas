# AI-MaaS - AI Model as a Service Platform
# Copyright (c) 2026 清如许 <solomonxu@163.com>
# SPDX-License-Identifier: Apache-2.0

"""Phase F 连续性验收：优化器/调度器恢复后的 LR 与 Loss 连续。"""

from __future__ import annotations

from pathlib import Path

import torch
from torch import nn

from model_trainer.training.state import load_training_state, save_training_state


def _model(seed: int = 0) -> nn.Module:
    torch.manual_seed(seed)
    return nn.Sequential(nn.Linear(4, 8), nn.Tanh(), nn.Linear(8, 1))


def _data() -> tuple[torch.Tensor, torch.Tensor]:
    torch.manual_seed(42)
    return torch.randn(64, 4), torch.randn(64, 1)


def _setup(model: nn.Module):
    opt = torch.optim.AdamW(model.parameters(), lr=1e-2, weight_decay=1e-4)
    sched = torch.optim.lr_scheduler.StepLR(opt, step_size=3, gamma=0.5)
    return opt, sched


def _step(model, opt, sched, x, y) -> tuple[float, float]:
    opt.zero_grad()
    loss = ((model(x) - y) ** 2).mean()
    loss.backward()
    opt.step()
    sched.step()
    return float(loss.detach()), float(sched.get_last_lr()[0])


def test_resume_matches_uninterrupted_loss_and_lr(tmp_path: Path) -> None:
    x, y = _data()

    # 连续训练 20 步
    model_full = _model(0)
    opt_full, sched_full = _setup(model_full)
    full: list[tuple[float, float]] = [
        _step(model_full, opt_full, sched_full, x, y) for _ in range(20)
    ]

    # 训练 10 步 → 保存 → 新实例恢复 → 再训练 10 步
    model_a = _model(0)
    opt_a, sched_a = _setup(model_a)
    for _ in range(10):
        _step(model_a, opt_a, sched_a, x, y)
    torch.save(model_a.state_dict(), tmp_path / "model.pt")
    save_training_state(tmp_path, optimizer=opt_a, scheduler=sched_a, step=10, epoch=0.5,
                        strategy="continuity")

    model_b = _model(1)
    model_b.load_state_dict(torch.load(tmp_path / "model.pt", map_location="cpu", weights_only=True))
    opt_b, sched_b = _setup(model_b)
    result = load_training_state(tmp_path, optimizer=opt_b, scheduler=sched_b)
    assert result.loaded and not result.weights_only
    assert sched_b.get_last_lr()[0] == full[9][1]

    resumed = [_step(model_b, opt_b, sched_b, x, y) for _ in range(10)]
    for (loss, lr), (exp_loss, exp_lr) in zip(resumed, full[10:]):
        assert abs(lr - exp_lr) < 1e-12
        assert abs(loss - exp_loss) < 1e-6


def test_weights_only_returns_degraded_result(tmp_path: Path) -> None:
    model = _model(0)
    opt, sched = _setup(model)
    save_training_state(tmp_path, optimizer=opt, scheduler=sched, step=3,
                        save_optimizer=False, save_scheduler=False)
    model2 = _model(1)
    opt2, sched2 = _setup(model2)
    result = load_training_state(tmp_path, optimizer=opt2, scheduler=sched2)
    assert result.weights_only and not result.loaded
    assert result.reason == "weights-only checkpoint"
    assert result.step == 3
    assert opt2.state == {}
