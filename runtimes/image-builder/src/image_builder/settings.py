"""镜像构建器配置（环境变量）。"""

from __future__ import annotations

import os
from dataclasses import dataclass


@dataclass
class BuilderSettings:
    """构建器设置。"""

    image_url: str
    internal_token: str
    node_id: str
    name: str
    host: str
    backend: str
    work_dir: str
    registry_url: str
    scan: bool
    sbom: bool
    sign: bool
    cache_ref: str
    offline: bool
    cosign_key: str
    cosign_insecure: bool
    registry_user: str
    registry_password: str
    push: bool
    tz: str = "Asia/Shanghai"
    event_retries: int = 5
    event_backoff_ms: int = 500
    event_max_backoff_ms: int = 8000
    event_spool_dir: str = ""

    @staticmethod
    def from_env() -> "BuilderSettings":
        """从环境变量读取。"""
        work_dir = os.environ.get("MAAS_BUILDER_WORK_DIR", "/tmp/maas-image-builder")
        return BuilderSettings(
            image_url=os.environ.get("MAAS_IMAGE_URL", "http://localhost:18092").rstrip("/"),
            internal_token=os.environ.get("MAAS_INTERNAL_TOKEN", ""),
            node_id=os.environ.get("MAAS_BUILDER_NODE_ID", "builder-local"),
            name=os.environ.get("MAAS_BUILDER_NAME") or _hostname(),
            host=os.environ.get("MAAS_BUILDER_HOST") or _hostname(),
            backend=os.environ.get("MAAS_BUILDER_BACKEND", "dry-run"),
            work_dir=work_dir,
            registry_url=os.environ.get("MAAS_REGISTRY_URL", ""),
            scan=os.environ.get("MAAS_BUILDER_SCAN", "false").lower() == "true",
            sbom=os.environ.get("MAAS_BUILDER_SBOM", "false").lower() == "true",
            sign=os.environ.get("MAAS_BUILDER_SIGN", "false").lower() == "true",
            cache_ref=os.environ.get("MAAS_BUILDER_CACHE_REF", ""),
            offline=os.environ.get("MAAS_BUILDER_OFFLINE", "false").lower() == "true",
            cosign_key=os.environ.get("MAAS_BUILDER_COSIGN_KEY", ""),
            cosign_insecure=os.environ.get("MAAS_BUILDER_COSIGN_INSECURE", "false").lower() == "true",
            registry_user=os.environ.get("MAAS_REGISTRY_USER", ""),
            registry_password=os.environ.get("MAAS_REGISTRY_PASSWORD", ""),
            push=os.environ.get("MAAS_BUILDER_PUSH", "true").lower() == "true",
            tz=os.environ.get("MAAS_TZ") or os.environ.get("TZ") or "Asia/Shanghai",
            event_retries=_int_env("MAAS_BUILDER_EVENT_RETRIES", 5),
            event_backoff_ms=_int_env("MAAS_BUILDER_EVENT_BACKOFF_MS", 500),
            event_max_backoff_ms=_int_env("MAAS_BUILDER_EVENT_MAX_BACKOFF_MS", 8000),
            event_spool_dir=os.environ.get("MAAS_BUILDER_EVENT_SPOOL_DIR")
            or os.path.join(work_dir, "event-spool"),
        )


def _hostname() -> str:
    """构建器实例名（默认容器主机名）。"""
    import socket
    try:
        return socket.gethostname()
    except Exception:  # noqa: BLE001
        return "image-builder"


def _int_env(name: str, default: int) -> int:
    """读取整型环境变量（非法值回退默认）。"""
    raw = os.environ.get(name)
    if raw is None or raw.strip() == "":
        return default
    try:
        return int(raw)
    except ValueError:
        return default
