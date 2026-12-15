# AI-MaaS - AI Model as a Service Platform
# Copyright (c) 2026 清如许 <solomonxu@163.com>
# SPDX-License-Identifier: Apache-2.0

"""图像分类加载器单测：jsonl 清单、dir-per-class、配方绑定。"""

from __future__ import annotations

import json

from model_trainer.training.loaders.dataset_image_class import collect, parse_manifest, scan_class_dirs
from model_trainer.config.recipes import resolve


def test_parse_manifest(tmp_path) -> None:
    (tmp_path / "images").mkdir()
    (tmp_path / "manifest.jsonl").write_text(
        json.dumps({"image": "images/a.png", "label": "cat"}) + "\n"
        + json.dumps({"image": "images/b.png", "label": "dog"}) + "\n",
        encoding="utf-8")
    rows = parse_manifest(tmp_path / "manifest.jsonl", tmp_path)
    assert len(rows) == 2
    assert rows[0]["label"] == "cat"
    assert rows[0]["image_path"].endswith("images/a.png")


def test_manifest_alias_keys(tmp_path) -> None:
    (tmp_path / "m.jsonl").write_text(
        json.dumps({"path": "x.png", "class": "c1"}) + "\n", encoding="utf-8")
    rows = parse_manifest(tmp_path / "m.jsonl", tmp_path)
    assert rows and rows[0]["label"] == "c1"


def test_scan_class_dirs(tmp_path) -> None:
    for cls in ("cat", "dog"):
        d = tmp_path / cls
        d.mkdir()
        (d / "1.png").write_bytes(b"x")
        (d / "2.png").write_bytes(b"x")
    rows = scan_class_dirs(tmp_path)
    assert {r["label"] for r in rows} == {"cat", "dog"}
    assert len(rows) == 4


def test_collect_prefers_manifest(tmp_path) -> None:
    (tmp_path / "cat").mkdir()
    (tmp_path / "cat" / "1.png").write_bytes(b"x")
    (tmp_path / "manifest.jsonl").write_text(
        json.dumps({"image": "cat/1.png", "label": "cat"}) + "\n", encoding="utf-8")
    rows = collect(tmp_path)
    assert len(rows) == 1     # 清单优先，不再目录扫描重复


def test_binding() -> None:
    b = resolve("vit-classification")
    assert (b.model_loader, b.dataset_loader, b.strategy) == ("hf", "image-class", "vit-lora")
