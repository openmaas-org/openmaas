# AI-MaaS - AI Model as a Service Platform
# Copyright (c) 2026 清如许 <solomonxu@163.com>
# SPDX-License-Identifier: Apache-2.0

"""机器人策略基模加载器（scratch）：行为克隆从零训练，基模字段仅占位。"""

from __future__ import annotations

from pathlib import Path
from typing import Any

from model_trainer.config.registry import MODEL_LOADER, register


class RobotScratchModelLoader:
    """机器人从零训练加载器（name="robot-scratch"）。"""

    name = "robot-scratch"

    def prepare(self, *, uri: str, storage: Any, work: Path) -> str:  # noqa: ARG002
        """忽略基模 URI，返回工作目录（策略自建策略网络）。"""
        base = work / "base"
        base.mkdir(parents=True, exist_ok=True)
        return str(base)


register(MODEL_LOADER, "robot-scratch")(RobotScratchModelLoader())
