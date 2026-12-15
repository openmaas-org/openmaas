# AI-MaaS - AI Model as a Service Platform
# Copyright (c) 2026 清如许 <solomonxu@163.com>
# SPDX-License-Identifier: Apache-2.0

"""ManifestBuilder 单测：整体 checksum 与总量计算。"""

from __future__ import annotations

import json

from model_puller.manifest import ManifestBuilder, ManifestEntry


def test_build_total_and_files() -> None:
    entries = [ManifestEntry("config.json", 10, "aa", "p/config.json"),
               ManifestEntry("model.safetensors", 20, None, "p/model.safetensors")]
    raw, checksum, total = ManifestBuilder().build(
        "Qwen/Qwen2.5-7B", "main", "main", "https://hf-mirror.com", entries)
    doc = json.loads(raw)
    assert total == 30
    assert doc["totalFiles"] == 2
    assert doc["files"][0]["path"] == "config.json"
    assert len(checksum) == 64


def test_checksum_is_stable() -> None:
    entries = [ManifestEntry("a", 1, "x", "o")]
    first = ManifestBuilder().build("r", "m", "m", "e", entries)
    second = ManifestBuilder().build("r", "m", "m", "e", entries)
    assert first[1] == second[1]
