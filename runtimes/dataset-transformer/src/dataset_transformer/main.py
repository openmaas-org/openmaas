# AI-MaaS - AI Model as a Service Platform
# Copyright (c) 2026 清如许 <solomonxu@163.com>
# SPDX-License-Identifier: Apache-2.0

"""dataset-transformer 入口：组装配置、连接器、处理器并启动。"""

from __future__ import annotations

import asyncio
import logging
import os

from maas_runtime.config import RuntimeConfig
from maas_runtime.connector import RuntimeConnector
from maas_runtime.health import start_health_server
from maas_runtime.protocol import RuntimeType
from maas_runtime.storage import MinioStorage
from dataset_transformer.handler import DatasetTransformHandler
from dataset_transformer.settings import TransformerSettings

logger = logging.getLogger(__name__)


def _runtime_config(settings: TransformerSettings) -> RuntimeConfig:
    """构造 SDK 运行时配置。"""
    return RuntimeConfig(
        hub_url=settings.hub_url, runtime_type="dataset-transformer", node_id=settings.node_id,
        tenant_id=settings.tenant_id, bootstrap_token=settings.bootstrap_token,
        minio_endpoint=settings.minio_endpoint, minio_access_key=settings.minio_access_key,
        minio_secret_key=settings.minio_secret_key, minio_secure=settings.minio_secure)


async def main() -> None:
    """启动派生处理器并常驻（断线自动重连）。"""
    settings = TransformerSettings()
    logger.info("[TRANSFORMER INIT] nodeId=%s hubUrl=%s tenantId=%s bucket=%s",
                settings.node_id, settings.hub_url, settings.tenant_id, settings.minio_bucket)
    storage = MinioStorage(settings.minio_endpoint, settings.minio_access_key,
                           settings.minio_secret_key, settings.minio_secure)
    connector = RuntimeConnector(_runtime_config(settings))
    start_health_server(name="dataset-transformer")
    handler = DatasetTransformHandler(connector, settings, storage)
    connector.register_handler(RuntimeType.DATASET_TRANSFORMER, handler)
    await connector.run_forever()


if __name__ == "__main__":
    logging.basicConfig(
        level=os.environ.get("MAAS_LOG_LEVEL", "INFO").upper(),
        format="%(asctime)s %(levelname)s %(name)s:%(lineno)d %(message)s")
    asyncio.run(main())
