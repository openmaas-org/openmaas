# AI-MaaS - AI Model as a Service Platform
# Copyright (c) 2026 清如许 <solomonxu@163.com>
# SPDX-License-Identifier: Apache-2.0

"""设备探测与训练配置解析单测（不依赖 torch 安装）。"""

from __future__ import annotations

import sys
import types

from maas_runtime import device
from maas_runtime.training import TrainConfig


def test_normalize_backend_defaults_to_dry_run() -> None:
    assert device.normalize_backend(None) == "dry-run"
    assert device.normalize_backend("") == "dry-run"
    assert device.normalize_backend("TPU") == "dry-run"
    assert device.normalize_backend(" GPU ") == "gpu"


def test_resolve_device_dry_run_and_cpu_do_not_need_torch() -> None:
    assert device.resolve_device("dry-run") == "dry-run"
    assert device.resolve_device("cpu") == "cpu"


def test_resolve_device_without_torch_falls_back_to_cpu(monkeypatch) -> None:
    monkeypatch.setattr(device, "_import_torch", lambda: None)
    assert device.resolve_device("auto") == "cpu"
    assert device.resolve_device("gpu") == "cpu"


def test_resolve_device_rocm(monkeypatch) -> None:
    fake = types.SimpleNamespace(
        __version__="2.3.0+rocm6.0",
        version=types.SimpleNamespace(hip="6.0.0"),
        cuda=types.SimpleNamespace(is_available=lambda: True),
    )
    monkeypatch.setattr(device, "_import_torch", lambda: fake)
    assert device.resolve_device("auto") == "cuda:0"
    assert device.resolve_device("gpu") == "cuda:0"
    assert device.resolve_mode("cuda:0") == "rocm-gpu"


def test_resolve_device_cuda(monkeypatch) -> None:
    fake = types.SimpleNamespace(
        __version__="2.3.0",
        version=types.SimpleNamespace(hip=None),
        cuda=types.SimpleNamespace(is_available=lambda: True),
    )
    monkeypatch.setattr(device, "_import_torch", lambda: fake)
    assert device.resolve_mode("cuda:0") == "cuda-gpu"


def test_train_config_defaults_backward_compatible() -> None:
    cfg = TrainConfig.from_spec({"baseModelUri": "s3://m/b", "datasetUri": "s3://d", "method": "lora"})
    assert cfg.backend == "dry-run"
    assert cfg.device == "dry-run"
    assert cfg.precision == "fp32"
    assert cfg.mode == "dry-run"
    assert cfg.lora.r == 8 and cfg.lora.alpha == 16


def test_train_config_parses_hyperparams(monkeypatch) -> None:
    monkeypatch.setattr(device, "_import_torch", lambda: None)
    cfg = TrainConfig.from_spec({
        "backend": "cpu",
        "precision": "bf16",
        "hyperparams": {
            "loraR": 16, "loraAlpha": 32, "lr": 1e-4, "epochs": 2,
            "maxSeqLen": 1024, "perDeviceBatchSize": 2, "gradAccumSteps": 8,
        },
    })
    assert cfg.backend == "cpu"
    assert cfg.device == "cpu"
    assert cfg.precision == "bf16"
    assert cfg.lora.r == 16 and cfg.lora.alpha == 32
    assert cfg.epochs == 2 and cfg.max_seq_len == 1024
    assert cfg.per_device_batch_size == 2 and cfg.grad_accum_steps == 8
