# AI-MaaS - AI Model as a Service Platform
# Copyright (c) 2026 清如许 <solomonxu@163.com>
# SPDX-License-Identifier: Apache-2.0

"""llamafactory_job：数据集格式探测与 alpaca 转换。"""

from __future__ import annotations

import json

from model_trainer.jobs.common import dataset_layout, to_alpaca
from model_trainer.jobs.llamafactory import _checkpoint_dirs, _upload_latest_checkpoint


def _write(path, rows):
    with open(path, "w", encoding="utf-8") as handle:
        for row in rows:
            handle.write(json.dumps(row, ensure_ascii=False) + "\n")


def test_dataset_layout_variants(tmp_path):
    text = tmp_path / "t.jsonl"
    _write(text, [{"text": "hi"}])
    assert dataset_layout(text) == ("pt", {"prompt": "text"})

    alpaca = tmp_path / "a.jsonl"
    _write(alpaca, [{"instruction": "q", "input": "", "output": "a"}])
    assert dataset_layout(alpaca)[0] == "sft"

    sg = tmp_path / "s.jsonl"
    _write(sg, [{"conversations": [{"role": "user", "content": "x"}]}])
    assert dataset_layout(sg) == ("sft", {})


def test_to_alpaca(tmp_path):
    src = tmp_path / "raw.jsonl"
    _write(src, [{"text": "sample row 0"}])
    dst = tmp_path / "data.jsonl"
    to_alpaca(src, dst)
    row = json.loads(dst.read_text(encoding="utf-8").strip())
    assert row == {"instruction": "sample row 0", "input": "", "output": "sample row 0"}


def test_checkpoint_dirs_and_upload(tmp_path):
    (tmp_path / "checkpoint-2").mkdir()
    (tmp_path / "checkpoint-10").mkdir()
    (tmp_path / "checkpoint-10" / "adapter_config.json").write_text("{}", encoding="utf-8")
    dirs = _checkpoint_dirs(tmp_path)
    assert [s for s, _ in dirs] == [2, 10]

    class _Storage:
        def __init__(self) -> None:
            self.keys: list[str] = []

        def upload(self, bucket, key, path) -> None:  # noqa: ANN001
            self.keys.append(key)

        def put_bytes(self, bucket, key, data) -> None:  # noqa: ANN001
            self.keys.append(key)

    class _Emitter:
        def __init__(self) -> None:
            self.lines: list[str] = []

        def log(self, level, message) -> None:  # noqa: ANN001
            self.lines.append(f"{level}:{message}")

        def progress(self, phase, value, **kwargs) -> None:  # noqa: ANN001
            self.lines.append(f"{phase}:{value}:{kwargs.get('metrics', {}).get('step')}")

    storage = _Storage()
    emitter = _Emitter()
    uploaded: set[int] = set()
    _upload_latest_checkpoint(storage, "b", "out/job", tmp_path, uploaded, 0, emitter)
    assert uploaded == {10}
    assert any("checkpoints/step_10/" in k for k in storage.keys)
    # 幂等：同一 step 不重复上传
    before = len(storage.keys)
    _upload_latest_checkpoint(storage, "b", "out/job", tmp_path, uploaded, 0, emitter)
    assert len(storage.keys) == before
