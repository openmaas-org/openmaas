# AI-MaaS - AI Model as a Service Platform
# Copyright (c) 2026 清如许 <solomonxu@163.com>
# SPDX-License-Identifier: Apache-2.0

"""ResumeManager 单测：暂存目录推导与偏移量。"""

from __future__ import annotations

from model_puller.resume import ResumeManager

TARGET = "s3://maas-models/base-models/tenant-0/9001/main/"


def test_part_path_layout(tmp_path) -> None:
    manager = ResumeManager(tmp_path)
    part = manager.part_path(TARGET, "sub/config.json")
    assert part.parent == tmp_path / "tenant-0" / "9001" / "main" / "sub"
    assert part.name == "config.json.part"


def test_offset_reflects_partial_file(tmp_path) -> None:
    manager = ResumeManager(tmp_path)
    part = manager.part_path(TARGET, "model.bin")
    assert manager.offset(part) == 0
    part.parent.mkdir(parents=True)
    part.write_bytes(b"abcde")
    assert manager.offset(part) == 5
