# AI-MaaS - AI Model as a Service Platform
# Copyright (c) 2026 清如许 <solomonxu@163.com>
# SPDX-License-Identifier: Apache-2.0

"""模型显存预算估算：按本地权重体积 + 运行时余量。"""

from __future__ import annotations

import math
from pathlib import Path

DEFAULT_FACTOR = 1.15
DEFAULT_OVERHEAD_MB = 1024
DEFAULT_MIN_MB = 1024
DEFAULT_FALLBACK_MB = 8192


def path_size_bytes(path: str | Path | None) -> int:
    """统计模型目录/单文件体积；不存在返回 0。"""
    if not path:
        return 0
    target = Path(path)
    if target.is_file():
        return target.stat().st_size
    if not target.is_dir():
        return 0
    total = 0
    for item in target.rglob("*"):
        if item.is_file():
            total += item.stat().st_size
    return total


def estimate_budget_from_size_bytes(size: int,
                                    default_mb: int = DEFAULT_FALLBACK_MB,
                                    factor: float = DEFAULT_FACTOR,
                                    overhead_mb: int = DEFAULT_OVERHEAD_MB,
                                    min_mb: int = DEFAULT_MIN_MB) -> int:
    """按已知字节数估算显存预算；0 回退默认值。"""
    if size <= 0:
        return max(1, int(default_mb))
    weights_mb = size / (1024 * 1024)
    return max(max(1, int(min_mb)),
               int(math.ceil(weights_mb * max(0.0, factor) + max(0, int(overhead_mb)))))


def estimate_model_budget_mb(path: str | Path | None,
                             adapter_path: str | Path | None = None,
                             default_mb: int = DEFAULT_FALLBACK_MB,
                             factor: float = DEFAULT_FACTOR,
                             overhead_mb: int = DEFAULT_OVERHEAD_MB,
                             min_mb: int = DEFAULT_MIN_MB) -> int:
    """按本地模型体积估算显存预算；无本地文件时回退默认值。"""
    size = path_size_bytes(path) + path_size_bytes(adapter_path)
    return estimate_budget_from_size_bytes(
        size, default_mb=default_mb, factor=factor,
        overhead_mb=overhead_mb, min_mb=min_mb)
