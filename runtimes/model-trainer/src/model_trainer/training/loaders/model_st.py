# AI-MaaS - AI Model as a Service Platform
# Copyright (c) 2026 清如许 <solomonxu@163.com>
# SPDX-License-Identifier: Apache-2.0

"""Sentence-Transformers / CrossEncoder 基模加载器：与 HF 一致（前缀下载/本地路径）。"""

from __future__ import annotations

from model_trainer.training.loaders.model_hf import HfModelLoader
from model_trainer.config.registry import MODEL_LOADER, register


class SentenceTransformerModelLoader(HfModelLoader):
    """句向量/重排基模加载器（name="st"）；prepare 行为同 HF。"""

    name = "st"


register(MODEL_LOADER, "st")(SentenceTransformerModelLoader())
