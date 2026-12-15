# AI-MaaS - AI Model as a Service Platform
# Copyright (c) 2026 清如许 <solomonxu@163.com>
# SPDX-License-Identifier: Apache-2.0

"""空闲卸载 TTL 统一语义：None=继承，0=禁用，>0=覆盖（秒）。"""

from __future__ import annotations


def resolve_idle_ttl(override: object, inherited: object = 0) -> float:
    """解析空闲 TTL；非法/负数按 0（禁用）处理。"""
    value = inherited if override is None else override
    try:
        seconds = float(value or 0)
    except (TypeError, ValueError):
        return 0.0
    return max(0.0, seconds)
