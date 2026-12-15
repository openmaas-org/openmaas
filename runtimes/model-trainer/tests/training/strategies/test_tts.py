# AI-MaaS - AI Model as a Service Platform
# Copyright (c) 2026 清如许 <solomonxu@163.com>
# SPDX-License-Identifier: Apache-2.0

"""TTS 策略单测：LoRA 目标、配方绑定、模块可加载（不依赖重运行时）。"""

from __future__ import annotations

from model_trainer.config.recipes import resolve
from model_trainer.training.strategies.tts_lora import _LORA_TARGETS


def test_lora_targets() -> None:
    assert set(_LORA_TARGETS) == {"q_proj", "k_proj", "v_proj", "out_proj"}


def test_binding() -> None:
    b = resolve("tts-lora")
    assert (b.model_loader, b.dataset_loader, b.strategy) == ("hf", "audio", "tts-lora")
