# AI-MaaS - AI Model as a Service Platform
# Copyright (c) 2026 清如许 <solomonxu@163.com>
# SPDX-License-Identifier: Apache-2.0

"""点云基模加载器（scratch）：点云分类从零训练，不使用预训练权重。

选择基模仅为满足平台作业字段（占位）；``prepare`` 仅准备一个空目录。
"""

from __future__ import annotations

from pathlib import Path
from typing import Any

from model_trainer.config.registry import MODEL_LOADER, register


class PointCloudScratchModelLoader:
    """点云从零训练加载器（name="pointcloud-scratch"）。"""

    name = "pointcloud-scratch"

    def prepare(self, *, uri: str, storage: Any, work: Path) -> str:  # noqa: ARG002
        """忽略基模 URI，返回工作目录（策略自建模型）。"""
        base = work / "base"
        base.mkdir(parents=True, exist_ok=True)
        return str(base)


register(MODEL_LOADER, "pointcloud-scratch")(PointCloudScratchModelLoader())
