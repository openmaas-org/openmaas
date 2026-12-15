# AI-MaaS - AI Model as a Service Platform
# Copyright (c) 2026 清如许 <solomonxu@163.com>
# SPDX-License-Identifier: Apache-2.0

"""Video-VQA loader 与策略辅助函数单测。"""

from __future__ import annotations

import json

from model_trainer.training.loaders.dataset_video_vqa import parse_manifest
from model_trainer.config.recipes import resolve
from model_trainer.training.strategies.video_vlm_lora import build_prompt, pick_frames


def test_pick_frames() -> None:
    frames = [f"f{i}.jpg" for i in range(10)]
    assert len(pick_frames(frames, 4)) == 4
    assert pick_frames(frames, 4)[0] == "f0.jpg"
    assert pick_frames(frames, 4)[-1] == "f9.jpg"
    assert pick_frames(frames[:2], 4) == ["f0.jpg", "f1.jpg", "f1.jpg", "f1.jpg"]
    assert pick_frames([], 4) == []


def test_build_prompt() -> None:
    p, full = build_prompt(3, "what?", "a cat", nested=True)
    assert p.count("<image>") == 3 and "what?" in p and p.endswith("Answer:")
    assert full.endswith("a cat")
    p2, full2 = build_prompt(2, "q", "a", nested=False)
    assert p2.startswith("<image><image>") and full2.endswith("a")


def test_parse_manifest(tmp_path) -> None:
    (tmp_path / "v1").mkdir()
    (tmp_path / "v1" / "0.jpg").write_bytes(b"x")
    (tmp_path / "m.jsonl").write_text(
        json.dumps({"frames": ["v1/0.jpg"], "question": "q", "answer": "a"}) + "\n"
        + json.dumps({"video": "missing.mp4", "question": "q2", "answer": "a2"}) + "\n",
        encoding="utf-8")
    recs = parse_manifest(tmp_path / "m.jsonl", tmp_path, tmp_path / "w", 4)
    assert len(recs) == 1 and recs[0]["frames"][0].endswith("0.jpg")


def test_binding() -> None:
    b = resolve("video-vqa-lora")
    assert (b.model_loader, b.dataset_loader, b.strategy) == ("hf", "video-vqa", "video-vlm-lora")


def test_filter_batch() -> None:
    from model_trainer.training.strategies.video_vlm_lora import filter_batch

    allowed = {"input_ids", "pixel_values", "labels"}
    out = filter_batch(allowed, {"input_ids": 1, "image_sizes": 2, "labels": 3})
    assert out == {"input_ids": 1, "labels": 3}
