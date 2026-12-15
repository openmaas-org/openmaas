# AI-MaaS - AI Model as a Service Platform
# Copyright (c) 2026 清如许 <solomonxu@163.com>
# SPDX-License-Identifier: Apache-2.0

"""provenance sidecar 配置。"""

from __future__ import annotations

from pathlib import Path

from pydantic_settings import BaseSettings, SettingsConfigDict


class ProvenanceSettings(BaseSettings):
    """溯源 sidecar 配置（MAAS_ 前缀）。"""

    model_config = SettingsConfigDict(env_prefix="MAAS_", env_file=".env", extra="ignore")

    port: int = 8097                                     # HTTP 端口
    enabled: bool = True                                 # 是否启用（关闭则 scan 返回 skipped）
    default_mode: str = "metadata"                       # metadata/weights
    work_dir: Path = Path("/data/provenance")            # 临时工作目录

    # ---- MinIO（下载待分析模型） ----
    minio_endpoint: str = "minio:9000"
    minio_access_key: str = "minioadmin"
    minio_secret_key: str = "minioadmin"
    minio_secure: bool = False
    minio_bucket: str = "maas-models"

    # ---- provenancekit ----
    cli: str = "provenancekit"                           # CLI 可执行文件
    cache_dir: str = "/data/provenance-cache"            # 指纹/特征缓存
    db_root: str = ""                                    # 自定义数据库根（离线指纹）
    top_k: int = 3
    threshold: float = 0.30
    timeout_s: int = 1800                                # 单次分析超时
    max_bytes: int = 4 * 1024 * 1024 * 1024              # weights 模式下载上限（默认 4GiB）
