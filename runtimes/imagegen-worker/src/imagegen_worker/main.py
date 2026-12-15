# AI-MaaS - AI Model as a Service Platform
# Copyright (c) 2026 清如许 <solomonxu@163.com>
# SPDX-License-Identifier: Apache-2.0

"""imagegen-worker 入口：连接 runtime hub，注册 IMAGEGEN_WORKER 处理器。"""

from __future__ import annotations

import asyncio
import logging
import os

from maas_runtime.config import RuntimeConfig
from maas_runtime.connector import RuntimeConnector
from maas_runtime.health import start_health_server
from maas_runtime.gpu_telemetry import GpuTelemetryClient
from maas_runtime.model_cache_gc import ModelCacheGC
from maas_runtime.protocol import RuntimeType
from maas_runtime.worker_metrics import WorkerMetrics
from imagegen_worker.engine import create_engine
from imagegen_worker.handler import ImageGenTaskHandler
from imagegen_worker.settings import ImageGenSettings

logger = logging.getLogger(__name__)


def _runtime_config(settings: ImageGenSettings) -> RuntimeConfig:
    """构造 SDK 运行时配置。"""
    return RuntimeConfig(
        hub_url=settings.hub_url, runtime_type=RuntimeType.IMAGEGEN_WORKER.value,
        node_id=settings.node_id, tenant_id=settings.tenant_id,
        bootstrap_token=settings.bootstrap_token,
        minio_endpoint=settings.minio_endpoint,
        minio_access_key=settings.minio_access_key,
        minio_secret_key=settings.minio_secret_key, minio_secure=settings.minio_secure)


async def main() -> None:
    """启动文生图运行时并常驻（断线自动重连）。"""
    settings = ImageGenSettings()
    logger.info("[IMAGEGEN INIT] nodeId=%s hubUrl=%s backend=%s device=%s cache=%s",
                settings.node_id, settings.hub_url, settings.imagegen_backend,
                settings.imagegen_device, settings.models_cache)
    if settings.imagegen_require_gpu:
        try:
            import torch  # noqa: PLC0415 - 允许 CPU/dry-run 环境不安装 torch
            available = bool(torch.cuda.is_available())
        except Exception:  # noqa: BLE001 - 依赖缺失按无 GPU 处理
            available = False
        if not available:
            raise RuntimeError(
                "MAAS_IMAGEGEN_REQUIRE_GPU=true 但容器未发现可用 GPU；"
                "请检查 /dev/kfd、/dev/dri、ROCm torch 与 GPU overlay")
    engine = create_engine(settings)
    metrics = WorkerMetrics(settings.node_id, RuntimeType.IMAGEGEN_WORKER.value)
    connector = RuntimeConnector(_runtime_config(settings))
    telemetry = (GpuTelemetryClient(
        settings.imagegen_gpu_governor_uri, settings.tenant_id, settings.node_id,
        os.getenv("MAAS_COMPONENT_ID", settings.node_id),
        os.getenv("MAAS_INTERNAL_TOKEN", ""))
        if settings.gpu_telemetry_enabled else None)
    handler = ImageGenTaskHandler(connector, settings, engine, metrics=metrics,
                                  telemetry=telemetry)
    await handler.ensure_worker_base_lease()
    connector.register_handler(RuntimeType.IMAGEGEN_WORKER, handler)
    connector.set_capabilities_provider(handler.capabilities)
    start_health_server(name="imagegen-worker", ready=lambda: handler.is_ready,
                        startup=lambda: handler.is_started)
    asyncio.create_task(_metrics_loop(handler))
    asyncio.create_task(_gpu_lease_loop(handler, settings.imagegen_gpu_lease_heartbeat_s))
    if telemetry is not None:
        asyncio.create_task(_telemetry_loop(handler, settings.gpu_stats_interval_s))
    if settings.model_cache_gc_enabled:
        gc = ModelCacheGC(
            handler.model_cache,
            max_bytes=settings.model_cache_max_bytes,
            base_ttl_days=settings.model_cache_base_ttl_days,
            adapter_ttl_days=settings.model_cache_adapter_ttl_days,
            high_watermark=settings.model_cache_high_watermark,
            low_watermark=settings.model_cache_low_watermark,
            protected_paths=handler.protected_cache_paths,
            is_busy=handler.is_loading,
            on_evict=handler.record_cache_eviction)
        asyncio.create_task(_cache_gc_loop(gc, settings.model_cache_gc_interval_s))
    try:
        await connector.run_forever()
    finally:
        await handler.release_worker_base_lease("shutdown")


async def _metrics_loop(handler: ImageGenTaskHandler) -> None:
    """定期刷新指标，并执行空闲模型卸载。"""
    while True:
        await asyncio.sleep(5)
        try:
            handler.publish_metrics()
        except Exception:  # noqa: BLE001 - 指标失败不影响主流程
            logger.debug("[WORKER METRICS] refresh failed", exc_info=True)
        try:
            await handler.maybe_unload_idle()
        except Exception:  # noqa: BLE001 - 卸载失败下一轮重试
            logger.warning("[IMAGEGEN IDLE UNLOAD] failed", exc_info=True)


async def _telemetry_loop(handler: ImageGenTaskHandler, interval_s: int) -> None:
    """周期上报缓存/卸载快照。"""
    while True:
        try:
            await asyncio.to_thread(handler.report_worker_stats)
        except Exception:  # noqa: BLE001 - 遥测失败不影响生成
            logger.warning("[GPU TELEMETRY] stats report failed", exc_info=True)
        await asyncio.sleep(max(15, int(interval_s)))


async def _gpu_lease_loop(handler: ImageGenTaskHandler, interval_s: int) -> None:
    """后台续租 residency lease；未持有租约时跳过。"""
    while True:
        await asyncio.sleep(max(10, int(interval_s)))
        try:
            await handler.heartbeat_gpu_lease()
        except Exception:  # noqa: BLE001 - 续租失败由 scheduler TTL 兜底
            logger.warning("[IMAGEGEN GPU LEASE] heartbeat failed", exc_info=True)


async def _cache_gc_loop(gc: ModelCacheGC, interval_s: int) -> None:
    """启动后延迟 5 分钟执行，之后按配置周期 GC。"""
    await asyncio.sleep(300)
    while True:
        try:
            await asyncio.to_thread(gc.run_once)
        except Exception:  # noqa: BLE001 - GC 失败不影响生成
            logger.exception("[MODEL CACHE GC] failed")
        await asyncio.sleep(max(300, interval_s))


if __name__ == "__main__":
    logging.basicConfig(
        level=os.environ.get("MAAS_LOG_LEVEL", "INFO").upper(),
        format="%(asctime)s %(levelname)s %(name)s:%(lineno)d %(message)s")
    asyncio.run(main())
