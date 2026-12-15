# AI-MaaS - AI Model as a Service Platform
# Copyright (c) 2026 清如许 <solomonxu@163.com>
# SPDX-License-Identifier: Apache-2.0

"""Alpaca SFT 编码测试。"""

from __future__ import annotations

from model_trainer.training.strategies.hf_peft import HfPeftStrategy


class _Tokenizer:
    eos_token = "</s>"

    def __call__(self, text: str, add_special_tokens: bool = False):
        return {"input_ids": list(range(len(text)))}


def test_alpaca_prompt_tokens_are_masked() -> None:
    """prompt 部分 label=-100，response 部分有 label。"""
    row = {"instruction": "Say hi", "input": "", "output": "hi"}
    encoded = HfPeftStrategy._encode_example(_Tokenizer(), "ignored", row, 128)
    labels = encoded["labels"]
    assert -100 in labels
    assert any(label != -100 for label in labels)
    assert len(labels) == len(encoded["input_ids"])


def test_max_len_truncates() -> None:
    """超长样本按 max_len 截断。"""
    row = {"instruction": "x" * 100, "input": "", "output": "y" * 100}
    encoded = HfPeftStrategy._encode_example(_Tokenizer(), "", row, 32)
    assert len(encoded["input_ids"]) == 32
    assert len(encoded["labels"]) == 32
