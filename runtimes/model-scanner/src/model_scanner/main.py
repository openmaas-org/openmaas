# AI-MaaS - AI Model as a Service Platform
# Copyright (c) 2026 清如许 <solomonxu@163.com>
# SPDX-License-Identifier: Apache-2.0

"""model-scanner 入口：组装配置、连接器、处理器并启动。"""

from __future__ import annotations

import asyncio
import logging
import os

from maas_runtime.config import RuntimeConfig
from maas_runtime.connector import RuntimeConnector
from maas_runtime.health import start_health_server
from maas_runtime.protocol import RuntimeCapabilities, RuntimeType
from maas_runtime.storage import MinioStorage
from model_scanner import capabilities
from model_scanner.handler import AssetScanHandler
from model_scanner.settings import ScannerSettings

logger = logging.getLogger(__name__)


def _runtime_config(settings: ScannerSettings) -> RuntimeConfig:
    """构造 SDK 运行时配置。"""
    return RuntimeConfig(
        hub_url=settings.hub_url, runtime_type="model-scanner", node_id=settings.node_id,
        tenant_id=settings.tenant_id, bootstrap_token=settings.bootstrap_token,
        minio_endpoint=settings.minio_endpoint, minio_access_key=settings.minio_access_key,
        minio_secret_key=settings.minio_secret_key, minio_secure=settings.minio_secure)


async def main() -> None:
    """启动扫描器并常驻（断线自动重连）。"""
    settings = ScannerSettings()
    logger.info(
        "[SCANNER INIT] nodeId=%s hubUrl=%s tenantId=%s bucket=%s verifyHashes=%s hashMaxBytes=%s",
        settings.node_id, settings.hub_url, settings.tenant_id, settings.minio_bucket,
        settings.verify_hashes, settings.hash_max_bytes)
    storage = MinioStorage(settings.minio_endpoint, settings.minio_access_key,
                           settings.minio_secret_key, settings.minio_secure)
    connector = RuntimeConnector(_runtime_config(settings))
    connector.set_capabilities_provider(
        lambda: RuntimeCapabilities.model_validate(capabilities.detect(settings)))
    logger.info("[SCANNER CAPABILITIES] %s", capabilities.detect(settings))
    start_health_server(name="model-scanner")
    handler = AssetScanHandler(connector, settings, storage)
    connector.register_handler(RuntimeType.MODEL_SCANNER, handler)
    await connector.run_forever()


if __name__ == "__main__":
    import logging

    logging.basicConfig(
        level=os.environ.get("MAAS_LOG_LEVEL", "INFO").upper(),
        format="%(asctime)s %(levelname)s %(name)s:%(lineno)d %(message)s")
    asyncio.run(main())
