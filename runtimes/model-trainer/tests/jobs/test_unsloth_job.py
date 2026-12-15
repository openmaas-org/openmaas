# AI-MaaS - AI Model as a Service Platform
# Copyright (c) 2026 清如许 <solomonxu@163.com>
# SPDX-License-Identifier: Apache-2.0

"""unsloth_job：数据转换与入口参数。"""

from __future__ import annotations

import json

from model_trainer.jobs.unsloth import _to_text


def test_to_text_variants(tmp_path):
    src = tmp_path / "raw.jsonl"
    rows = [
        {"text": "plain"},
        {"instruction": "Q", "input": "I", "output": "A"},
        {"conversations": [{"role": "user", "content": "u"}, {"role": "assistant", "content": "a"}]},
    ]
    src.write_text("\n".join(json.dumps(r, ensure_ascii=False) for r in rows) + "\n",
                   encoding="utf-8")
    dst = tmp_path / "train.jsonl"
    assert _to_text(src, dst) == 3
    out = [json.loads(line)["text"] for line in dst.read_text(encoding="utf-8").splitlines()]
    assert out[0] == "plain"
    assert "Q" in out[1] and "A" in out[1]
    assert "u" in out[2] and "a" in out[2]
