# AI-MaaS - AI Model as a Service Platform
# Copyright (c) 2026 清如许 <solomonxu@163.com>
# SPDX-License-Identifier: Apache-2.0

"""视觉语言（VLM/LLaVA 式）基模加载器：与 HF 一致（MinIO 前缀下载/本地路径）。"""

from __future__ import annotations

from model_trainer.training.loaders.model_hf import HfModelLoader
from model_trainer.config.registry import MODEL_LOADER, register


class LlavaModelLoader(HfModelLoader):
    """VLM 基模加载器（name="llava"）；prepare 行为同 HF。"""

    name = "llava"


register(MODEL_LOADER, "llava")(LlavaModelLoader())
