# AI-MaaS - AI Model as a Service Platform
# Copyright (c) 2026 清如许 <solomonxu@163.com>
# SPDX-License-Identifier: Apache-2.0

"""dataset-indexer 配置：全部可用 MAAS_ 前缀环境变量覆盖。"""

from __future__ import annotations

from pathlib import Path

from pydantic_settings import BaseSettings, SettingsConfigDict


class IndexerSettings(BaseSettings):
    """数据集检索索引配置。"""

    model_config = SettingsConfigDict(env_prefix="MAAS_", env_file=".env", extra="ignore")

    hub_url: str = "ws://localhost:8082/ws/dataset"
    bootstrap_token: str = ""
    node_id: str = "dataset-indexer-local"
    tenant_id: int = 0

    minio_endpoint: str = "localhost:9000"
    minio_access_key: str = ""
    minio_secret_key: str = ""
    minio_secure: bool = False
    minio_bucket: str = "maas-datasets"

    staging_dir: Path = Path("./data/dataset-indexer")
    max_concurrency: int = 1
    max_docs: int = 200000                 # 建索引最大文档数（超出截断并在报告标注）
    max_doc_chars: int = 8000              # 单文档纳入索引的最大字符数
    max_file_bytes: int = 128 * 1024 * 1024
