# AI-MaaS - AI Model as a Service Platform
# Copyright (c) 2026 清如许 <solomonxu@163.com>
# SPDX-License-Identifier: Apache-2.0

"""dataset-scanner 配置：全部可用 MAAS_ 前缀环境变量覆盖。"""

from __future__ import annotations

from pathlib import Path

from pydantic_settings import BaseSettings, SettingsConfigDict


class DatasetScannerSettings(BaseSettings):
    """数据集收尾扫描器配置。"""

    model_config = SettingsConfigDict(env_prefix="MAAS_", env_file=".env", extra="ignore")

    # ---- WebSocket / 节点身份 ----
    hub_url: str = "ws://localhost:8082/ws/dataset"    # Java dataset hub 地址
    bootstrap_token: str = ""                           # 静态 bootstrap token
    node_id: str = "dataset-scanner-local"              # 节点唯一标识
    tenant_id: int = 0                                  # 租户 ID，M0 固定 0

    # ---- MinIO ----
    minio_endpoint: str = "localhost:9000"              # MinIO 地址（不含 scheme）
    minio_access_key: str = ""                          # AK
    minio_secret_key: str = ""                          # SK
    minio_secure: bool = False                          # 是否 https
    minio_bucket: str = "maas-datasets"                 # 数据集桶

    # ---- 扫描行为 ----
    staging_dir: Path = Path("./data/dataset-scanner")  # 临时目录
    progress_throttle_s: float = 1.0                    # 进度上报节流（秒）
    max_concurrency: int = 2                            # 并发任务上限
    sample_max_bytes: int = 64 * 1024 * 1024            # 超过该字节数的文件不逐行计数（rows=null）
    license_max_bytes: int = 1 * 1024 * 1024            # 许可/README 读取上限
    hash_verify: bool = False                           # 是否重算 sha256（默认仅比大小，避免大文件读回）
