# AI-MaaS - AI Model as a Service Platform
# Copyright (c) 2026 清如许 <solomonxu@163.com>
# SPDX-License-Identifier: Apache-2.0

"""配方 → 运行时组件绑定单测。"""

from __future__ import annotations

from model_trainer.config.recipes import DEFAULT, resolve


def test_default_and_unknown() -> None:
    assert resolve(None) == DEFAULT
    assert resolve("nope") == DEFAULT
    assert DEFAULT.strategy == "hf-peft"


def test_whisper_binding() -> None:
    b = resolve("whisper-lora")
    assert (b.model_loader, b.dataset_loader, b.strategy) == ("whisper", "audio", "whisper-lora")


def test_vlm_binding() -> None:
    b = resolve("vlm-lora")
    assert (b.model_loader, b.dataset_loader, b.strategy) == ("llava", "multimodal", "vlm-lora")


def test_eval_bindings() -> None:
    assert resolve("eval-task").strategy == "eval-task"
    assert resolve("eval-asr").dataset_loader == "audio"
    assert resolve("eval-asr").strategy == "eval-asr"


def test_distill_binding() -> None:
    b = resolve("distill-seqkd")
    assert (b.model_loader, b.dataset_loader, b.strategy) == ("hf", "text", "hf-peft")


def test_c1_bindings() -> None:
    assert resolve("embedding-sft").model_loader == "st"
    assert resolve("embedding-sft").dataset_loader == "pair"
    assert resolve("reranker-sft").strategy == "reranker-sft"


def test_dpo_binding() -> None:
    b = resolve("dpo-lora")
    assert (b.model_loader, b.dataset_loader, b.strategy) == ("hf", "preference", "dpo")
