# AI-MaaS - AI Model as a Service Platform
# Copyright (c) 2026 清如许 <solomonxu@163.com>
# SPDX-License-Identifier: Apache-2.0

"""容器资源读取（供阈值按内存配额伸缩）。"""

from __future__ import annotations


def memory_limit_bytes() -> int:
    """读取容器 cgroup 内存上限（v2 memory.max / v1 memory.limit_in_bytes）；未知返回 0。"""
    for path in ("/sys/fs/cgroup/memory.max",
                 "/sys/fs/cgroup/memory/memory.limit_in_bytes"):
        try:
            with open(path, "r", encoding="utf-8") as fh:
                raw = fh.read().strip()
            if raw and raw != "max":
                n = int(raw)
                if 0 < n < (1 << 60):
                    return n
        except Exception:  # noqa: BLE001
            continue
    return 0
