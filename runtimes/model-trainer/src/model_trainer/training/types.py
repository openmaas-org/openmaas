# AI-MaaS - AI Model as a Service Platform
# Copyright (c) 2026 清如许 <solomonxu@163.com>
# SPDX-License-Identifier: Apache-2.0

"""训练运行时公共数据类型（避免模块间循环依赖）。"""

from __future__ import annotations

from dataclasses import dataclass, field
from typing import Any


@dataclass
class TrainArtifact:
    """训练产物。"""

    uri: str
    checksum: str
    size_bytes: int
    files: list[str] = field(default_factory=list)
    metrics: dict[str, Any] = field(default_factory=dict)
