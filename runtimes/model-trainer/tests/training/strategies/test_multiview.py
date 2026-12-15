# AI-MaaS - AI Model as a Service Platform
# Copyright (c) 2026 清如许 <solomonxu@163.com>
# SPDX-License-Identifier: Apache-2.0

"""多视图 loader 与 PSNR 单测。"""

from __future__ import annotations

import json

from model_trainer.training.loaders.dataset_multiview import collect, parse_manifest, scan_dirs
from model_trainer.config.recipes import resolve
from model_trainer.training.strategies.multiview_diffusion_lora import psnr


def test_parse_grouped_rows(tmp_path) -> None:
    (tmp_path / "o").mkdir()
    (tmp_path / "manifest.jsonl").write_text(
        json.dumps({"object": "o", "image": "o/v30.png", "azimuth": 30}) + "\n"
        + json.dumps({"object": "o", "image": "o/v0.png", "azimuth": 0}) + "\n", encoding="utf-8")
    grouped = parse_manifest(tmp_path / "manifest.jsonl", tmp_path)
    assert list(grouped) == ["o"]
    assert grouped["o"][0].endswith("v0.png")     # 按 azimuth 排序


def test_parse_aggregate_and_dir(tmp_path) -> None:
    (tmp_path / "a").mkdir(); (tmp_path / "a" / "1.png").write_bytes(b"x"); (tmp_path / "a" / "2.png").write_bytes(b"x")
    assert len(scan_dirs(tmp_path)["a"]) == 2
    (tmp_path / "m.jsonl").write_text(json.dumps({"object": "a", "views": ["a/1.png", "a/2.png"]}) + "\n", encoding="utf-8")
    assert len(collect(tmp_path)["a"]) == 2


def test_psnr() -> None:
    assert psnr([[0.0, 1.0]], [[0.0, 1.0]]) > 90
    assert psnr([[0.0, 1.0]], [[0.0, 0.0]]) < 20


def test_binding() -> None:
    b = resolve("i2-3d-multiview")
    assert (b.model_loader, b.dataset_loader, b.strategy) == ("diffusers", "multiview", "multiview-diffusion-lora")
