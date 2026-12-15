# AI-MaaS - AI Model as a Service Platform
# Copyright (c) 2026 清如许 <solomonxu@163.com>
# SPDX-License-Identifier: Apache-2.0

"""偏好数据集加载器（DPO）单测：字段别名、messages 会话、无效行过滤。"""

from __future__ import annotations

from model_trainer.training.loaders.dataset_preference import to_record


def test_three_field() -> None:
    r = to_record({"prompt": "P", "chosen": "C", "rejected": "R"})
    assert r == {"prompt": "P", "chosen": "C", "rejected": "R"}


def test_aliases() -> None:
    r = to_record({"instruction": "P", "response": "C", "negative": "R"})
    assert r == {"prompt": "P", "chosen": "C", "rejected": "R"}


def test_from_messages() -> None:
    row = {"messages": [{"role": "user", "content": "Q"},
                        {"role": "assistant", "content": "A"}],
           "rejected": "B"}
    r = to_record(row)
    assert r == {"prompt": "Q", "chosen": "A", "rejected": "B"}


def test_invalid_returns_none() -> None:
    assert to_record({"prompt": "P", "chosen": "C"}) is None      # 缺 rejected
    assert to_record({"prompt": "P", "rejected": "R"}) is None    # 缺 chosen
