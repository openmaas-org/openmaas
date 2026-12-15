# AI-MaaS - AI Model as a Service Platform
# Copyright (c) 2026 清如许 <solomonxu@163.com>
# SPDX-License-Identifier: Apache-2.0

"""model-ollama-worker 入口。"""

from __future__ import annotations

import asyncio
import logging
import os

from maas_runtime.config import RuntimeConfig
from maas_runtime.connector import RuntimeConnector
from maas_runtime.health import start_health_server
from maas_runtime.model_cache_gc import ModelCacheGC
from maas_runtime.protocol import RuntimeCapabilities, RuntimeType
from model_ollama_worker.handler import ServeTaskHandler
from model_ollama_worker.settings import ServerSettings

logger = logging.getLogger(__name__)


def _runtime_config(settings: ServerSettings) -> RuntimeConfig:
    return RuntimeConfig(
        hub_url=settings.hub_url, runtime_type="model-ollama-worker", node_id=settings.node_id,
        tenant_id=settings.tenant_id, bootstrap_token=settings.bootstrap_token)


def _capabilities() -> RuntimeCapabilities:
    """声明可承接的推理后端，供 serving 按 engine 路由。"""
    return RuntimeCapabilities(backends=["ollama", "dry-run"])


async def main() -> None:
    """启动推理器并常驻。"""
    settings = ServerSettings()
    logger.info(
        "[OLLAMA WORKER INIT] nodeId=%s gpuNodeId=%s hubUrl=%s tenantId=%s mode=%s "
        "ollamaUrl=%s ollamaModel=%s advertiseHost=%s",
        settings.node_id, settings.gpu_node_id or "auto", settings.hub_url, settings.tenant_id,
        settings.mode, settings.ollama_url, settings.ollama_model, settings.advertise_host)
    connector = RuntimeConnector(_runtime_config(settings))
    connector.set_capabilities_provider(_capabilities)
    start_health_server(name="model-ollama-worker")
    handler = ServeTaskHandler(connector, settings)
    await handler.cleanup_views()
    entries = handler.cache.entries()
    logger.info("[MODEL CACHE] entries=%s root=%s", len(entries), settings.models_cache)
    await handler.ensure_worker_base_lease()
    connector.register_handler(RuntimeType.OLLAMA_WORKER, handler)
    asyncio.create_task(_gpu_lease_loop(handler, settings.gpu_lease_heartbeat_s))
    asyncio.create_task(_worker_stats_loop(handler, settings.gpu_stats_interval_s))
    if settings.ollama_guard_enabled and settings.mode != "dry_run":
        asyncio.create_task(_ollama_guard_loop(handler, settings.ollama_guard_interval_s))
    if settings.model_cache_gc_enabled:
        gc = ModelCacheGC(
            handler.cache,
            max_bytes=settings.model_cache_max_bytes,
            base_ttl_days=settings.model_cache_base_ttl_days,
            adapter_ttl_days=settings.model_cache_adapter_ttl_days,
            high_watermark=settings.model_cache_high_watermark,
            low_watermark=settings.model_cache_low_watermark,
            protected_paths=handler.protected_cache_paths,
            is_busy=handler.is_loading,
            on_evict=handler.record_cache_eviction,
        )
        asyncio.create_task(_cache_gc_loop(gc, settings.model_cache_gc_interval_s))
    try:
        await connector.run_forever()
    finally:
        await handler.release_all_leases()
        await handler.release_worker_base_lease()


async def _worker_stats_loop(handler: ServeTaskHandler, interval_s: int) -> None:
    """周期上报缓存/卸载累计计数，供 GPU 仪表盘展示。"""
    while True:
        try:
            await asyncio.to_thread(handler.report_worker_stats)
        except Exception:  # noqa: BLE001 - 遥测失败不影响服务
            logger.warning("[GPU TELEMETRY] stats report failed", exc_info=True)
        await asyncio.sleep(max(15, int(interval_s)))


async def _gpu_lease_loop(handler: ServeTaskHandler, interval_s: int) -> None:
    """后台续租 Ollama 基础/模型租约。"""
    while True:
        await asyncio.sleep(max(10, int(interval_s)))
        try:
            await handler.heartbeat_gpu_leases()
            await handler.heartbeat_cache_leases()
        except Exception:  # noqa: BLE001 - TTL 兜底
            logger.warning("[SERVER GPU LEASE] heartbeat failed", exc_info=True)


async def _cache_gc_loop(gc: ModelCacheGC, interval_s: int) -> None:
    """后台执行共享模型缓存 GC。"""
    while True:
        await asyncio.sleep(max(60, int(interval_s)))
        try:
            await asyncio.to_thread(gc.run_once)
        except Exception:  # noqa: BLE001 - GC 失败不影响服务
            logger.warning("[MODEL CACHE GC] run failed", exc_info=True)


async def _ollama_guard_loop(handler: ServeTaskHandler, interval_s: int) -> None:
    """后台巡检绕过 inference worker 的 Ollama 模型。"""
    while True:
        await asyncio.sleep(max(5, int(interval_s)))
        try:
            await handler.guard_ollama_models()
        except Exception:  # noqa: BLE001 - 巡检失败不影响主流程
            logger.warning("[OLLAMA GUARD] inspect failed", exc_info=True)


if __name__ == "__main__":
    import logging

    logging.basicConfig(
        level=os.environ.get("MAAS_LOG_LEVEL", "INFO").upper(),
        format="%(asctime)s %(levelname)s %(name)s:%(lineno)d %(message)s")
    asyncio.run(main())
