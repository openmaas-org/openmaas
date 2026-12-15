# AI-MaaS - AI Model as a Service Platform
# Copyright (c) 2026 清如许 <solomonxu@163.com>
# SPDX-License-Identifier: Apache-2.0

"""dataset-importer 配置：全部可用 MAAS_ 前缀环境变量覆盖。"""

from __future__ import annotations

from pathlib import Path

from pydantic_settings import BaseSettings, SettingsConfigDict


class ImporterSettings(BaseSettings):
    """数据集导入器配置。"""

    model_config = SettingsConfigDict(env_prefix="MAAS_", env_file=".env", extra="ignore")

    # ---- WebSocket / 节点身份 ----
    hub_url: str = "ws://localhost:8082/ws/dataset"   # Java dataset hub 地址
    bootstrap_token: str = ""                          # 静态 bootstrap token
    node_id: str = "dataset-importer-1"                # 节点唯一标识
    tenant_id: int = 0                                 # 租户 ID，M0 固定 0

    # ---- MinIO ----
    minio_endpoint: str = "localhost:9000"             # MinIO 地址（不含 scheme）
    minio_access_key: str = ""                         # AK
    minio_secret_key: str = ""                         # SK
    minio_secure: bool = False                         # 是否 https
    minio_bucket: str = "maas-datasets"                # 数据集桶

    # ---- 平台设置（admin-service） ----
    admin_url: str = ""                                # admin-service 内部地址；非空则启动读取平台设置

    # ---- HuggingFace ----
    hf_endpoint: str = "https://hf-mirror.com"         # 镜像地址
    hf_token: str = ""                                 # 默认 token（secretRef 缺省时使用）
    hf_disable_xet: bool = True                        # 禁用 hf_hub Xet 后端（走经典 HTTP，兼容镜像）
    max_redirects: int = 16                            # 单文件重定向最大跳数
    download_concurrency: int = 4                      # 文件并发下载数
    http_read_timeout_s: float = 600.0                 # 单次 socket 读超时（秒），大文件单次读上限

    # ---- ModelScope ----
    modelscope_endpoint: str = "https://modelscope.cn"  # 端点（官方或镜像）
    modelscope_token: str = ""                          # 访问令牌，公开数据集可空

    # ---- 通用 HTTP 源 ----
    http_token: str = ""                               # Bearer Token（与 authorization 二选一）
    http_authorization: str = ""                       # 完整 Authorization 头（优先）
    http_allowed_hosts: str = ""                       # 允许访问的主机（逗号分隔）；空=仅公网
    http_head_size: bool = False                       # 列文件时是否 HEAD 获取大小（URL/清单少量时建议开）

    # ---- 本地主机路径源 ----
    local_allowed_roots: str = ""                      # 允许的挂载根目录（逗号分隔；空=禁用）

    # ---- SFTP 源 ----
    sftp_user: str = ""                                # 默认用户名（可省略，用 repoId 内 user）
    sftp_password: str = ""                            # 口令
    sftp_key_path: str = ""                            # 私钥文件路径
    sftp_key: str = ""                                 # 私钥内容（PEM；与 key_path 二选一）
    sftp_allowed_hosts: str = ""                       # 允许的 SFTP 主机（逗号分隔；空=不限制）
    sftp_auto_add_host_key: bool = True                # 是否自动信任主机公钥（生产建议 false）

    # ---- 导入行为 ----
    staging_dir: Path = Path("./data/staging")         # 暂存目录（仅小文件落盘）
    progress_throttle_s: float = 1.0                   # 进度上报节流（秒）
    import_timeout_s: int = 0                           # 任务总超时（秒）；0 表示不限制
    large_file_threshold_bytes: int = 32 * 1024 * 1024  # 大文件阈值（≥ 走流式分片直传）
    part_size_bytes: int = 16 * 1024 * 1024             # 直传分片大小（MinIO 下限 5MiB）
    file_max_retries: int = 8                           # 单文件（含续传）最大尝试次数
