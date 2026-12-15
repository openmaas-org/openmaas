# AI-MaaS - AI Model as a Service Platform
# Copyright (c) 2026 清如许 <solomonxu@163.com>
# SPDX-License-Identifier: Apache-2.0

"""模型显存预算估算测试。"""

from pathlib import Path

from maas_runtime.model_budget import (
    estimate_budget_from_size_bytes,
    estimate_model_budget_mb,
    path_size_bytes,
)


def test_estimate_from_file_and_fallback(tmp_path: Path) -> None:
    model = tmp_path / "model.bin"
    model.write_bytes(b"x" * (10 * 1024 * 1024))
    assert path_size_bytes(model) == 10 * 1024 * 1024
    assert estimate_model_budget_mb(model, default_mb=8192) == 1036
    assert estimate_model_budget_mb(tmp_path / "missing", default_mb=4096) == 4096


def test_estimate_adapter_and_custom_overhead() -> None:
    base = 10 * 1024 * 1024
    assert estimate_budget_from_size_bytes(base, overhead_mb=2048) == 2060
    assert estimate_budget_from_size_bytes(0, default_mb=2048) == 2048
