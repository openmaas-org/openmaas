# AI-MaaS - AI Model as a Service Platform
# Copyright (c) 2026 清如许 <solomonxu@163.com>
# SPDX-License-Identifier: Apache-2.0

"""CLIP 对比策略单测：Recall 指标、LoRA 目标、配方绑定。"""

from __future__ import annotations

from model_trainer.config.recipes import resolve
from model_trainer.training.strategies.clip_contrastive import _LORA_TARGETS, recall_at_k


def test_recall_perfect_and_random() -> None:
    diag = [[0.9, 0.1, 0.0], [0.2, 0.8, 0.1], [0.1, 0.2, 0.7]]
    assert recall_at_k(diag, 1) == 1.0
    anti = [[0.0, 0.1, 0.9], [0.1, 0.8, 0.2], [0.7, 0.2, 0.1]]
    assert recall_at_k(anti, 1) < 0.5


def test_lora_targets_and_binding() -> None:
    assert set(_LORA_TARGETS) == {"q_proj", "v_proj"}
    b = resolve("clip-contrastive")
    assert (b.model_loader, b.dataset_loader, b.strategy) == ("hf", "multimodal", "clip-contrastive")
