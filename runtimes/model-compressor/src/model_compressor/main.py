# AI-MaaS - AI Model as a Service Platform
# Copyright (c) 2026 清如许 <solomonxu@163.com>
# SPDX-License-Identifier: Apache-2.0

"""model-compressor 入口。"""

from __future__ import annotations

import asyncio
import logging
import os

from maas_runtime.config import RuntimeConfig
from maas_runtime.connector import RuntimeConnector
from maas_runtime.health import start_health_server
from maas_runtime.protocol import RuntimeCapabilities, RuntimeType
from maas_runtime.storage import MinioStorage
from model_compressor.handler import CompressTaskHandler
from maas_runtime.platform_settings import apply_env_defaults, fetch_settings
from model_compressor.settings import CompressorSettings

logger = logging.getLogger(__name__)


def _capabilities(settings: CompressorSettings) -> RuntimeCapabilities:
    """上报可承接的压缩方法，供控制面按方法路由。"""
    backends = [item.strip() for item in settings.compressor_backends.split(",") if item.strip()]
    return RuntimeCapabilities(backends=backends)


def _runtime_config(settings: CompressorSettings) -> RuntimeConfig:
    return RuntimeConfig(
        hub_url=settings.hub_url, runtime_type="model-compressor", node_id=settings.node_id,
        tenant_id=settings.tenant_id, bootstrap_token=settings.bootstrap_token,
        minio_endpoint=settings.minio_endpoint, minio_access_key=settings.minio_access_key,
        minio_secret_key=settings.minio_secret_key, minio_secure=settings.minio_secure)


async def main() -> None:
    """启动压缩器并常驻。"""
    settings = CompressorSettings()
    apply_env_defaults(fetch_settings(settings.admin_url, settings.tenant_id))
    logger.info(
        "[COMPRESSOR INIT] nodeId=%s hubUrl=%s tenantId=%s dryRun=%s dryRunSteps=%s",
        settings.node_id, settings.hub_url, settings.tenant_id,
        settings.dry_run, settings.dry_run_steps)
    storage = MinioStorage(settings.minio_endpoint, settings.minio_access_key,
                           settings.minio_secret_key, settings.minio_secure)
    connector = RuntimeConnector(_runtime_config(settings))
    connector.set_capabilities_provider(lambda: _capabilities(settings))
    start_health_server(name="model-compressor")
    handler = CompressTaskHandler(connector, settings, storage)
    connector.register_handler(RuntimeType.MODEL_COMPRESSOR, handler)
    asyncio.create_task(_gpu_lease_loop(handler, settings.gpu_lease_heartbeat_s))
    await connector.run_forever()


async def _gpu_lease_loop(handler: CompressTaskHandler, interval_s: int) -> None:
    """后台续租压缩任务租约。"""
    while True:
        await asyncio.sleep(max(10, int(interval_s)))
        try:
            await handler.heartbeat_gpu_leases()
        except Exception:  # noqa: BLE001 - TTL 兜底
            logger.warning("[COMPRESSOR GPU LEASE] heartbeat failed", exc_info=True)


if __name__ == "__main__":
    import logging

    logging.basicConfig(
        level=os.environ.get("MAAS_LOG_LEVEL", "INFO").upper(),
        format="%(asctime)s %(levelname)s %(name)s:%(lineno)d %(message)s")
    asyncio.run(main())
