# AI-MaaS - AI Model as a Service Platform
# Copyright (c) 2026 清如许 <solomonxu@163.com>
# SPDX-License-Identifier: Apache-2.0

"""机器人评估用空数据加载器：评估策略从 policyUri 读取，不需要训练数据。"""

from __future__ import annotations

from pathlib import Path
from typing import Any

from model_trainer.config.registry import DATASET_LOADER, register
from model_trainer.training.sampling import SamplingConfig


class RobotEvalDatasetLoader:
    """评估占位 loader（name="robot-eval"）。"""

    name = "robot-eval"

    def load(self, *, uri: str, storage: Any, work: Path, sampling: SamplingConfig,
             max_samples: int, stream_threshold: int) -> tuple[list[str], dict[str, Any]]:
        return [], {"format": "robot-eval", "records": 0}

    def load_records(self, *, uri: str, storage: Any, work: Path, sampling: SamplingConfig,
                     max_samples: int, stream_threshold: int) -> tuple[list[dict[str, Any]], dict[str, Any]]:
        return [], {"format": "robot-eval", "records": 0}

    def load_rows(self, *, uri: str, storage: Any, work: Path) -> list[dict[str, Any]]:
        return []


register(DATASET_LOADER, "robot-eval")(RobotEvalDatasetLoader())
