# AI-MaaS - AI Model as a Service Platform
# Copyright (c) 2026 清如许 <solomonxu@163.com>
# SPDX-License-Identifier: Apache-2.0

"""model-puller 配置：全部可用 MAAS_ 前缀环境变量覆盖。"""

from __future__ import annotations

from pathlib import Path

from pydantic import PrivateAttr
from pydantic_settings import BaseSettings, SettingsConfigDict


class PullerSettings(BaseSettings):
    """拉取器配置。"""

    model_config = SettingsConfigDict(env_prefix="MAAS_", env_file=".env", extra="ignore")

    # 平台设置下发的 token 原值：用于任务开始时识别“平台值”并刷新，显式 env/构造值不覆盖
    _platform_hf_token: str | None = PrivateAttr(default=None)
    _platform_ms_token: str | None = PrivateAttr(default=None)

    # ---- WebSocket / 节点身份 ----
    hub_url: str = "ws://localhost:8081/ws/runtime"   # Java hub 地址
    bootstrap_token: str = ""                          # 静态 bootstrap token（与后端一致）
    node_id: str = "puller-local"                      # 节点唯一标识
    tenant_id: int = 0                                 # 租户 ID，M0 固定 0

    # ---- MinIO ----
    minio_endpoint: str = "localhost:9000"             # MinIO 地址（不含 scheme）
    minio_access_key: str = ""                         # AK
    minio_secret_key: str = ""                         # SK
    minio_secure: bool = False                         # 是否 https
    minio_bucket: str = "maas-models"                  # 模型桶

    # ---- 平台设置（admin-service） ----
    admin_url: str = ""                                # admin-service 内部地址；非空则启动读取平台设置

    # ---- HuggingFace ----
    hf_endpoint: str = "https://hf-mirror.com"         # 镜像地址；同步导出 HF_ENDPOINT
    hf_official_endpoint: str = "https://huggingface.co"  # gated/私有仓库回退官方地址
    hf_token: str = ""                                 # 默认 token（secretRef 缺省时使用）

    # ---- ModelScope ----
    modelscope_endpoint: str = "https://modelscope.cn"  # 端点；同步导出 MODELSCOPE_ENDPOINT
    modelscope_cache: str = ""                         # 缓存目录；同步导出 MODELSCOPE_CACHE
    modelscope_offline: bool = False                   # 离线模式；导出 MODELSCOPE_OFFLINE=1
    ms_token: str = ""                                 # 默认 MS token（可空）

    # ---- 下载行为 ----
    staging_dir: Path = Path("./data/staging")         # 断点暂存目录（生产用 PVC 路径）
    max_parallel_files: int = 4                        # 并行下载文件数
    chunk_size: int = 8 * 1024 * 1024                  # 分块读取大小（字节）
    max_retries: int = 3                               # 单文件重试次数
    retry_backoff_base: float = 1.0                    # 退避基数（秒）
    connect_timeout_s: float = 10.0                    # 连接超时（秒）
    read_timeout_s: float = 60.0                       # 读取超时（秒）
    progress_throttle_s: float = 1.0                   # 进度上报节流（秒）
    dry_run: bool = False                              # 仅校验来源/仓库与参数，不实际下载
    puller_stream_upload: bool = True                  # 流式直传：源流按分片直传 MinIO（不落本地盘）；默认开
    puller_stream_part_mib: int = 64                   # 流式直传分片大小（MiB，最小 5）
