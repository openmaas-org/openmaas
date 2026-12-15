# AI-MaaS - AI Model as a Service Platform
# Copyright (c) 2026 清如许 <solomonxu@163.com>
# SPDX-License-Identifier: Apache-2.0

"""时序（timeseries）基模加载器：config-only（结构默认值，无预训练权重）。

基模目录可含 ``timeseries_config.json``（context/patch/d_model 等默认值）；
缺失时由策略使用内置默认。prepare 行为同 HF（前缀下载/本地路径）。
"""

from __future__ import annotations

from model_trainer.training.loaders.model_hf import HfModelLoader
from model_trainer.config.registry import MODEL_LOADER, register


class TimeSeriesModelLoader(HfModelLoader):
    """时序基模加载器（name="timeseries"）；config-only，无权重。"""

    name = "timeseries"


register(MODEL_LOADER, "timeseries")(TimeSeriesModelLoader())
