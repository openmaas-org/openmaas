# AI-MaaS - AI Model as a Service Platform
# Copyright (c) 2026 清如许 <solomonxu@163.com>
# SPDX-License-Identifier: Apache-2.0

"""C3 RL/GRPO：规则奖励与注册/绑定单测（不依赖 torch）。"""

from __future__ import annotations

from model_trainer.config import registry
from model_trainer.config.recipes import resolve
from model_trainer.training.strategies.grpo_rule import rule_reward


def test_rule_reward_contains_and_exact() -> None:
    assert rule_reward("The answer is 4", "4", "contains") == 1.0
    assert rule_reward("nothing", "4", "contains") == 0.0
    assert rule_reward("Paris", "paris", "exact") == 1.0
    assert rule_reward("Paris.", "paris", "exact") == 0.0


def test_grpo_registered_and_bound() -> None:
    registry.load_builtin()
    assert "grpo-rule" in registry.names(registry.STRATEGY)
    b = resolve("grpo-rule")
    assert (b.model_loader, b.dataset_loader, b.strategy) == ("hf", "text", "grpo-rule")
