# AI-MaaS - AI Model as a Service Platform
# Copyright (c) 2026 清如许 <solomonxu@163.com>
# SPDX-License-Identifier: Apache-2.0

"""视频分类加载器单测：清单/dir、配方绑定、LoRA 目标。"""

from __future__ import annotations

import json

from model_trainer.training.loaders.dataset_video_class import collect, parse_manifest, scan_class_dirs
from model_trainer.config.recipes import resolve
from model_trainer.training.strategies.video_class import _LORA_TARGETS


def test_parse_manifest(tmp_path) -> None:
    (tmp_path / "videos").mkdir()
    (tmp_path / "manifest.jsonl").write_text(
        json.dumps({"video": "videos/a.mp4", "label": "walk"}) + "\n"
        + json.dumps({"clip": "videos/b.mkv", "action": "run"}) + "\n", encoding="utf-8")
    rows = parse_manifest(tmp_path / "manifest.jsonl", tmp_path)
    assert len(rows) == 2
    assert rows[0]["label"] == "walk"
    assert rows[0]["video_path"].endswith("videos/a.mp4")


def test_scan_class_dirs(tmp_path) -> None:
    for cls in ("walk", "run"):
        d = tmp_path / cls
        d.mkdir()
        (d / "1.mp4").write_bytes(b"x")
    rows = scan_class_dirs(tmp_path)
    assert {r["label"] for r in rows} == {"walk", "run"}


def test_collect_prefers_manifest(tmp_path) -> None:
    (tmp_path / "walk").mkdir()
    (tmp_path / "walk" / "1.mp4").write_bytes(b"x")
    (tmp_path / "manifest.jsonl").write_text(
        json.dumps({"video": "walk/1.mp4", "label": "walk"}) + "\n", encoding="utf-8")
    assert len(collect(tmp_path)) == 1


def test_binding_and_targets() -> None:
    assert set(_LORA_TARGETS) == {"query", "value"}
    b = resolve("video-classification")
    assert (b.model_loader, b.dataset_loader, b.strategy) == ("hf", "video-class", "video-class")
