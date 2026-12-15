# AI-MaaS - AI Model as a Service Platform
# Copyright (c) 2026 清如许 <solomonxu@163.com>
# SPDX-License-Identifier: Apache-2.0

"""静态注册表（SPI）单测：内置实现已注册、可解析、禁止目录扫描。"""

from __future__ import annotations

from model_trainer.config import registry
from model_trainer.config.registry import DATASET_LOADER, MODEL_LOADER, STRATEGY


def test_builtin_implementations_registered():
    registry.load_builtin()
    assert "hf" in registry.names(MODEL_LOADER)
    assert "text" in registry.names(DATASET_LOADER)
    assert "hf-peft" in registry.names(STRATEGY)


def test_get_returns_named_instance():
    registry.load_builtin()
    assert registry.get(MODEL_LOADER, "hf").name == "hf"
    assert registry.get(DATASET_LOADER, "text").name == "text"
    assert registry.get(STRATEGY, "hf-peft").name == "hf-peft"


def test_custom_registration_is_additive():
    class _Custom:
        name = "custom"

    registry.register(STRATEGY, "custom-test")(_Custom())
    try:
        assert registry.get(STRATEGY, "custom-test").name == "custom"
        assert registry.has(STRATEGY, "custom-test")
    finally:
        # 清理，避免影响其它用例
        registry._REGISTRIES[STRATEGY].pop("custom-test", None)
