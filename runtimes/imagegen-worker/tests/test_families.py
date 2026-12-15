# AI-MaaS - AI Model as a Service Platform
# Copyright (c) 2026 清如许 <solomonxu@163.com>
# SPDX-License-Identifier: Apache-2.0

"""模型家族识别与适配器选择。"""

from __future__ import annotations

from pathlib import Path

from imagegen_worker.families import (
    GENERIC,
    QWEN_IMAGE,
    SDXL,
    Z_IMAGE,
    adapter_for,
    detect_family,
)


def _model(tmp_path: Path, class_name: str) -> Path:
    tmp_path.mkdir(parents=True, exist_ok=True)
    (tmp_path / "model_index.json").write_text(
        f'{{"_class_name":"{class_name}"}}', encoding="utf-8")
    return tmp_path


def test_detect_family_by_pipeline_class(tmp_path: Path) -> None:
    assert detect_family(_model(tmp_path / "qwen", "QwenImage21Pipeline")) == QWEN_IMAGE
    assert detect_family(_model(tmp_path / "z", "ZImagePipeline")) == Z_IMAGE
    assert detect_family(_model(tmp_path / "sdxl", "StableDiffusionXLPipeline")) == SDXL
    assert detect_family(_model(tmp_path / "other", "OtherPipeline")) == GENERIC


def test_adapter_for_returns_family_adapter(tmp_path: Path) -> None:
    engine = object()
    assert adapter_for(engine, _model(tmp_path, "QwenImage21Pipeline")).spec == QWEN_IMAGE
