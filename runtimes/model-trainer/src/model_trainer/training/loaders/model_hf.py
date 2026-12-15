# AI-MaaS - AI Model as a Service Platform
# Copyright (c) 2026 清如许 <solomonxu@163.com>
# SPDX-License-Identifier: Apache-2.0

"""基模加载器（HuggingFace 格式）：MinIO 前缀下载或直接用本地路径。"""

from __future__ import annotations

import logging
from pathlib import Path
from typing import Any

from maas_runtime.storage import MinioStorage
from model_trainer.config.registry import MODEL_LOADER, register

logger = logging.getLogger(__name__)


class HfModelLoader:
    """内置基模加载器（name="hf"）。"""

    name = "hf"

    def prepare(self, *, uri: str, storage: Any, work: Path) -> str:
        """把 baseModelUri 变为本地可训练路径（s3:// 前缀下载）。"""
        if uri.startswith("s3://"):
            bucket, prefix = MinioStorage.parse_uri(uri)
            dest = work / "base"
            names = storage.download_prefix(bucket, prefix, dest)
            logger.info("[TRAINER LORA] downloaded base objects=%d", len(names))
            return str(dest)
        return uri


register(MODEL_LOADER, "hf")(HfModelLoader())
