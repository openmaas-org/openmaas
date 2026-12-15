# AI-MaaS - AI Model as a Service Platform
# Copyright (c) 2026 清如许 <solomonxu@163.com>
# SPDX-License-Identifier: Apache-2.0

"""通用格式化/进度辅助。"""

from __future__ import annotations


def clamp_percent(done: int, total: int) -> float:
    """计算百分比并钳制到 [0, 100]。

    统一口径：``done`` 与 ``total`` 必须同一粒度（整体对整体、文件对文件），
    避免累计字节除以单文件大小导致的越界百分比。
    """
    if not total or total <= 0:
        return 0.0
    value = done * 100.0 / total
    return max(0.0, min(100.0, value))


def clamp_int_percent(done: int, total: int) -> int:
    """整数百分比（0..100）。"""
    return int(clamp_percent(done, total))
