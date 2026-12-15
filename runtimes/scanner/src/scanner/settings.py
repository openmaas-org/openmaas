"""扫描器配置（环境变量）。"""

from __future__ import annotations

import os
import socket
from dataclasses import dataclass


@dataclass
class ScannerSettings:
    """扫描器设置。"""

    image_url: str
    internal_token: str
    node_id: str
    name: str
    host: str
    registry_url: str

    @staticmethod
    def from_env() -> "ScannerSettings":
        """从环境变量读取。"""
        host = os.environ.get("MAAS_SCANNER_HOST") or _hostname()
        return ScannerSettings(
            image_url=os.environ.get("MAAS_IMAGE_URL", "http://localhost:18092").rstrip("/"),
            internal_token=os.environ.get("MAAS_INTERNAL_TOKEN", ""),
            node_id=os.environ.get("MAAS_NODE_ID", "image-scanner-local"),
            name=os.environ.get("MAAS_SCANNER_NAME") or _hostname(),
            host=host,
            registry_url=os.environ.get("MAAS_REGISTRY_URL", ""),
        )


def _hostname() -> str:
    """主机名（默认实例名）。"""
    try:
        return socket.gethostname()
    except Exception:  # noqa: BLE001
        return "image-scanner"
