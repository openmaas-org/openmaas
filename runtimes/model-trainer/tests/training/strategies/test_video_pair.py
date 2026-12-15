# AI-MaaS - AI Model as a Service Platform
# Copyright (c) 2026 清如许 <solomonxu@163.com>
# SPDX-License-Identifier: Apache-2.0

"""Video-to-Video loader（REDS zip 对）与 PSNR/SSIM 单测。"""

from __future__ import annotations

import zipfile

from model_trainer.training.loaders.dataset_video_pair import (
    collect,
    collect_zips,
    find_zip_pair,
    pair_clips,
    zip_clip_index,
)
from model_trainer.config.recipes import resolve
from model_trainer.training.strategies.video_diffusion_lora import psnr


def _make_zip(path, top: str, clips: dict[str, int]) -> None:
    """构造 REDS 风格 zip：<top>/<clip>/00000000.png。"""
    with zipfile.ZipFile(path, "w") as zf:
        for clip, n in clips.items():
            for i in range(n):
                zf.writestr(f"{top}/{clip}/{i:08d}.png", b"x")


def test_find_zip_pair(tmp_path) -> None:
    _make_zip(tmp_path / "val_blur_bicubic.zip", "blur", {"a": 1})
    _make_zip(tmp_path / "val_sharp_bicubic.zip", "sharp", {"a": 1})
    pair = find_zip_pair(tmp_path)
    assert pair is not None
    assert pair[0].name == "val_blur_bicubic.zip"
    assert pair[1].name == "val_sharp_bicubic.zip"


def test_clip_index_and_pair(tmp_path) -> None:
    _make_zip(tmp_path / "blur.zip", "blur", {"000/1": 3})
    _make_zip(tmp_path / "sharp.zip", "sharp", {"000/1": 3})
    src = zip_clip_index(tmp_path / "blur.zip")
    tgt = zip_clip_index(tmp_path / "sharp.zip")
    assert list(src) == ["000/1"]            # 去掉 zip 内部顶层目录，跨 zip 可比
    paired = pair_clips(src, tgt)
    assert len(paired["000/1"]) == 3         # 按文件名配对
    assert paired["000/1"][0][0].endswith("00000000.png")


def test_collect_zips_extracts_and_caps(tmp_path) -> None:
    _make_zip(tmp_path / "val_blur_bicubic.zip", "blur", {"c/00000000": 6})
    _make_zip(tmp_path / "val_sharp_bicubic.zip", "sharp", {"c/00000000": 6})
    work = tmp_path / "work"
    records = collect_zips(tmp_path, work, max_frames=3)
    assert len(records) == 1
    rec = records[0]
    assert rec["id"] == "c/00000000"
    assert len(rec["source"]) == 3 and len(rec["target"]) == 3
    # 源/目标分目录落盘，可被策略直接读取
    assert all("/source/" in p for p in rec["source"])
    assert all("/target/" in p for p in rec["target"])
    assert all(__import__("os").path.exists(p) for p in rec["source"] + rec["target"])


def test_collect_empty(tmp_path) -> None:
    assert collect(tmp_path, tmp_path / "w", 0) == []


def test_psnr() -> None:
    assert psnr([[0.0, 1.0]], [[0.0, 1.0]]) > 90
    assert psnr([[0.0, 1.0]], [[0.0, 0.0]]) < 20


def test_binding() -> None:
    b = resolve("video-to-video")
    assert (b.model_loader, b.dataset_loader, b.strategy) == (
        "diffusers", "video-pair", "video-diffusion-lora")


def test_temporal_residual_identity_and_shape() -> None:
    """时序残差：零初始化 → 初始恒等；[B,T,C,H,W] 形状保持。"""
    torch = __import__("pytest").importorskip("torch")
    from model_trainer.training.strategies.video_diffusion_lora import VideoDiffusionLoraStrategy

    strat = VideoDiffusionLoraStrategy()
    mod = strat._temporal_module(torch, 4, {"temporal_kernel": 3})
    x = torch.randn(1, 6, 4, 8, 8)
    y = mod(x)
    assert tuple(y.shape) == (1, 6, 4, 8, 8)
    assert torch.allclose(x, y, atol=1e-6)          # 零初始化 proj → 恒等


def test_frame_chunks() -> None:
    """分块：整除/余数/不切分/空。"""
    from model_trainer.training.strategies.video_diffusion_lora import frame_chunks

    assert frame_chunks(16, 4) == [(0, 4), (4, 8), (8, 12), (12, 16)]
    assert frame_chunks(5, 4) == [(0, 4), (4, 5)]
    assert frame_chunks(3, 0) == [(0, 3)]        # 0 = 不切分
    assert frame_chunks(3, 99) == [(0, 3)]
    assert frame_chunks(0, 4) == []
