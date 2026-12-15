# AI-MaaS - AI Model as a Service Platform
# Copyright (c) 2026 清如许 <solomonxu@163.com>
# SPDX-License-Identifier: Apache-2.0

"""TrainConfig 解析：超参覆盖（含 image_size）。"""

from __future__ import annotations

from maas_runtime.training import TrainConfig


def test_image_size_default_zero() -> None:
    cfg = TrainConfig.from_spec({"backend": "cpu"})
    assert cfg.image_size == 0


def test_image_size_snake_and_camel() -> None:
    assert TrainConfig.from_spec({"hyperparams": {"image_size": 64}}).image_size == 64
    assert TrainConfig.from_spec({"hyperparams": {"imageSize": 128}}).image_size == 128
    assert TrainConfig.from_spec({"hyperparams": {"resolution": 256}}).image_size == 256


def test_other_hyperparams_still_parsed() -> None:
    cfg = TrainConfig.from_spec(
        {"backend": "rocm", "hyperparams": {"epochs": 2, "lr": 1e-4, "lora_r": 4}})
    assert cfg.epochs == 2
    assert cfg.lora.r == 4
