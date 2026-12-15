# AI-MaaS - AI Model as a Service Platform
# Copyright (c) 2026 清如许 <solomonxu@163.com>
# SPDX-License-Identifier: Apache-2.0

"""dataset-transformer 配置：全部可用 MAAS_ 前缀环境变量覆盖。"""

from __future__ import annotations

from pathlib import Path

from pydantic_settings import BaseSettings, SettingsConfigDict


class TransformerSettings(BaseSettings):
    """数据集派生处理器配置。"""

    model_config = SettingsConfigDict(env_prefix="MAAS_", env_file=".env", extra="ignore")

    hub_url: str = "ws://localhost:8082/ws/dataset"    # Java dataset hub 地址
    bootstrap_token: str = ""
    node_id: str = "dataset-transformer-local"
    tenant_id: int = 0

    minio_endpoint: str = "localhost:9000"
    minio_access_key: str = ""
    minio_secret_key: str = ""
    minio_secure: bool = False
    minio_bucket: str = "maas-datasets"

    staging_dir: Path = Path("./data/dataset-transformer")
    progress_throttle_s: float = 1.0
    max_concurrency: int = 1
    max_file_bytes: int = 256 * 1024 * 1024       # 单文件处理上限（超限跳过并标注）
