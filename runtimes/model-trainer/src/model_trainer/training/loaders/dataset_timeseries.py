# AI-MaaS - AI Model as a Service Platform
# Copyright (c) 2026 清如许 <solomonxu@163.com>
# SPDX-License-Identifier: Apache-2.0

"""时序数据集加载器（timeseries）：长表 csv/tsv/jsonl/parquet 按行读取。

长表约定：列含时间戳（可选，如 ``time``/``timestamp``/``date``）、数值通道，以及可选的
序列标识列（如 ``id``/``series``）。窗口切分/归一化由训练策略完成。
"""

from __future__ import annotations

import logging
from pathlib import Path
from typing import Any

from model_trainer.training.loaders.dataset_tabular import TabularDatasetLoader
from model_trainer.config.registry import DATASET_LOADER, register

logger = logging.getLogger(__name__)


@register(DATASET_LOADER, "timeseries")
class TimeSeriesDatasetLoader(TabularDatasetLoader):
    """时序长表加载器（name="timeseries"）；复用表格读取逻辑。"""

    name = "timeseries"


register(DATASET_LOADER, "timeseries")(TimeSeriesDatasetLoader())
