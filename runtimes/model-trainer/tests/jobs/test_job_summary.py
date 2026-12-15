# AI-MaaS - AI Model as a Service Platform
# Copyright (c) 2026 清如许 <solomonxu@163.com>
# SPDX-License-Identifier: Apache-2.0

"""任务摘要与脱敏单测。"""

from __future__ import annotations

from model_trainer.jobs.unified import _redact_hyperparams, _redact_value


def test_redact_secret_like_keys() -> None:
    hp = {
        "hf_token": "secret-value",
        "api_key": "k",
        "access_key": "a",
        "password": "p",
        "nested": {"secret_word": "s", "tokenizer_name": "gpt2"},
        "learning_rate": 1e-4,
        "token_budget": 128,
    }
    out = _redact_hyperparams(hp)
    assert out["hf_token"] == "***"
    assert out["api_key"] == "***"
    assert out["access_key"] == "***"
    assert out["password"] == "***"
    assert out["nested"]["secret_word"] == "***"
    assert out["nested"]["tokenizer_name"] == "gpt2"     # tokenizer 不掩码
    assert out["learning_rate"] == 1e-4
    assert out["token_budget"] == "***"                  # 含 token 的键名掩码


def test_redact_lists_and_empty() -> None:
    assert _redact_value([{"hf_token": "x"}, "plain"]) == [{"hf_token": "***"}, "plain"]
    assert _redact_hyperparams({}) == {}
