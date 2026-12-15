# AI-MaaS - AI Model as a Service Platform
# Copyright (c) 2026 清如许 <solomonxu@163.com>
# SPDX-License-Identifier: Apache-2.0

"""扩散（diffusers）基模加载器：与 HF 一致（前缀下载/本地路径）。

diffusers 管线目录含 unet/vae/text_encoder/tokenizer/scheduler 等子目录，
统一按前缀下载到本地目录后由策略加载。
"""

from __future__ import annotations

from model_trainer.training.loaders.model_hf import HfModelLoader
from model_trainer.config.registry import MODEL_LOADER, register


class DiffusersModelLoader(HfModelLoader):
    """扩散基模加载器（name="diffusers"）；prepare 行为同 HF。"""

    name = "diffusers"


register(MODEL_LOADER, "diffusers")(DiffusersModelLoader())
