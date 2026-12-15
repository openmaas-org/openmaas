# AI-MaaS - AI Model as a Service Platform
# Copyright (c) 2026 清如许 <solomonxu@163.com>
# SPDX-License-Identifier: Apache-2.0

"""ColBERT 单测：MaxSim、检索指标、LoRA 目标、配方绑定。"""

from __future__ import annotations

from model_trainer.config.recipes import resolve
from model_trainer.training.strategies.colbert_late_interaction import _LORA_TARGETS, retrieval_metrics


def test_retrieval_metrics() -> None:
    m = retrieval_metrics([0.9, 0.2], [0.1, 0.5])
    assert m["recall@1"] == 0.5
    assert m["mrr"] == 0.75


def test_lora_targets_and_binding() -> None:
    assert set(_LORA_TARGETS) == {"query", "value"}
    b = resolve("colbert-retrieval")
    assert (b.model_loader, b.dataset_loader, b.strategy) == ("hf", "pair", "colbert")
