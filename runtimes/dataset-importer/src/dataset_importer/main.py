# AI-MaaS - AI Model as a Service Platform
# Copyright (c) 2026 清如许 <solomonxu@163.com>
# SPDX-License-Identifier: Apache-2.0

"""dataset-importer 入口：组装配置、连接器、抓取器与处理器并启动。"""

from __future__ import annotations

import asyncio
import logging
import os

from maas_runtime.config import RuntimeConfig
from maas_runtime.connector import RuntimeConnector
from maas_runtime.health import start_health_server
from maas_runtime.protocol import RuntimeType
from maas_runtime.storage import MinioStorage
from dataset_importer.fetcher import (
    HttpSourceFetcher,
    HuggingFaceFetcher,
    LocalPathFetcher,
    ModelScopeHttpFetcher,
    RawHttpFetcher,
    SftpFetcher,
)
from dataset_importer.handler import ImportTaskHandler
from dataset_importer.platform_settings import apply_platform_settings
from dataset_importer.settings import ImporterSettings

logger = logging.getLogger(__name__)


def _apply_hf_env(settings: ImporterSettings) -> None:
    """导入 huggingface_hub 前设置 HF 环境：镜像端点 + 禁用 Xet（兼容镜像的经典 HTTP）。"""
    os.environ.setdefault("HF_ENDPOINT", settings.hf_endpoint)
    if settings.hf_disable_xet:
        os.environ.setdefault("HF_HUB_DISABLE_XET", "1")
        os.environ.setdefault("HF_XET_DISABLE", "1")


def _runtime_config(settings: ImporterSettings) -> RuntimeConfig:
    """构造 SDK 运行时配置。"""
    return RuntimeConfig(
        hub_url=settings.hub_url, runtime_type="dataset-importer", node_id=settings.node_id,
        tenant_id=settings.tenant_id, bootstrap_token=settings.bootstrap_token,
        minio_endpoint=settings.minio_endpoint, minio_access_key=settings.minio_access_key,
        minio_secret_key=settings.minio_secret_key, minio_secure=settings.minio_secure)


async def main() -> None:
    """启动数据集导入器并常驻（断线自动重连）。"""
    settings = ImporterSettings()
    apply_platform_settings(settings)
    _apply_hf_env(settings)
    logger.info("[IMPORTER INIT] nodeId=%s hubUrl=%s tenantId=%s bucket=%s hfEndpoint=%s xetDisabled=%s",
                settings.node_id, settings.hub_url, settings.tenant_id,
                settings.minio_bucket, settings.hf_endpoint, settings.hf_disable_xet)
    # 降噪：httpx/httpcore 的每请求 INFO 日志在大仓库下会刷屏
    logging.getLogger("httpx").setLevel(logging.WARNING)
    logging.getLogger("httpcore").setLevel(logging.WARNING)
    storage = MinioStorage(settings.minio_endpoint, settings.minio_access_key,
                           settings.minio_secret_key, settings.minio_secure)
    connector = RuntimeConnector(_runtime_config(settings))
    start_health_server(name="dataset-importer")
    # 按来源构造抓取器：HF 走自研 httpx（镜像经典 HTTP，避免 Xet）或 huggingface_hub；
    # ModelScope 走自研 httpx（分页 tree + 查询式下载，302→CDN 支持 Range 续传）。
    hf_fetcher = (RawHttpFetcher(settings.hf_endpoint, settings.hf_token,
                                 max_redirects=settings.max_redirects,
                                 concurrency=settings.download_concurrency,
                                 timeout=settings.http_read_timeout_s)
                  if settings.hf_disable_xet
                  else HuggingFaceFetcher(settings.hf_endpoint, settings.hf_token))
    ms_fetcher = ModelScopeHttpFetcher(settings.modelscope_endpoint, settings.modelscope_token,
                                       max_redirects=settings.max_redirects,
                                       concurrency=settings.download_concurrency,
                                       timeout=settings.http_read_timeout_s)
    http_fetcher = HttpSourceFetcher(
        token=settings.http_token, authorization=settings.http_authorization,
        allowed_hosts=[h for h in settings.http_allowed_hosts.split(",") if h.strip()],
        head_size=settings.http_head_size,
        max_redirects=settings.max_redirects,
        concurrency=settings.download_concurrency,
        timeout=settings.http_read_timeout_s)
    local_fetcher = LocalPathFetcher(
        allowed_roots=[r for r in settings.local_allowed_roots.split(",") if r.strip()])
    sftp_fetcher = SftpFetcher(
        user=settings.sftp_user, password=settings.sftp_password,
        key_path=settings.sftp_key_path, key=settings.sftp_key,
        allowed_hosts=[h for h in settings.sftp_allowed_hosts.split(",") if h.strip()],
        auto_add_host_key=settings.sftp_auto_add_host_key)
    handler = ImportTaskHandler(connector, settings, storage, {
        "hf": hf_fetcher, "modelscope": ms_fetcher, "http": http_fetcher,
        "local": local_fetcher, "sftp": sftp_fetcher,
    })
    connector.register_handler(RuntimeType.DATASET_IMPORTER, handler)
    await connector.run_forever()


if __name__ == "__main__":
    logging.basicConfig(
        level=os.environ.get("MAAS_LOG_LEVEL", "INFO").upper(),
        format="%(asctime)s %(levelname)s %(name)s:%(lineno)d %(message)s")
    asyncio.run(main())
