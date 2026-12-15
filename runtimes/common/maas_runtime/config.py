# AI-MaaS - AI Model as a Service Platform
# Copyright (c) 2026 清如许 <solomonxu@163.com>
# SPDX-License-Identifier: Apache-2.0

"""运行时配置（环境变量驱动）。"""

from __future__ import annotations

import os
from dataclasses import dataclass


@dataclass(frozen=True)
class RuntimeConfig:
    hub_url: str
    runtime_type: str
    node_id: str
    tenant_id: int
    bootstrap_token: str
    heartbeat_interval_seconds: int = 30
    minio_endpoint: str = ""
    minio_access_key: str = ""
    minio_secret_key: str = ""
    minio_secure: bool = False

    @staticmethod
    def from_env() -> "RuntimeConfig":
        return RuntimeConfig(
            hub_url=os.environ.get("MAAS_HUB_URL", "wss://localhost/ws/runtime"),
            runtime_type=os.environ.get("MAAS_RUNTIME_TYPE", "model-trainer"),
            node_id=os.environ.get("MAAS_NODE_ID", "local-node"),
            tenant_id=int(os.environ.get("MAAS_TENANT_ID", "1")),
            bootstrap_token=os.environ.get("MAAS_BOOTSTRAP_TOKEN", ""),
            heartbeat_interval_seconds=int(os.environ.get("MAAS_HEARTBEAT_SECONDS", "30")),
            minio_endpoint=os.environ.get("MAAS_MINIO_ENDPOINT", ""),
            minio_access_key=os.environ.get("MAAS_MINIO_ACCESS_KEY", ""),
            minio_secret_key=os.environ.get("MAAS_MINIO_SECRET_KEY", ""),
            minio_secure=os.environ.get("MAAS_MINIO_SECURE", "false").lower() == "true",
        )
