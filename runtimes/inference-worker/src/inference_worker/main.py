# AI-MaaS - AI Model as a Service Platform
# Copyright (c) 2026 清如许 <solomonxu@163.com>
# SPDX-License-Identifier: Apache-2.0

"""inference-worker 入口。"""

from __future__ import annotations

import asyncio
import logging
import os
import threading

from maas_runtime.config import RuntimeConfig
from maas_runtime.connector import RuntimeConnector
from maas_runtime.health import start_health_server
from maas_runtime.gpu_telemetry import GpuTelemetryClient
from maas_runtime.qos import QosClient, QosScope
from maas_runtime.protocol import RuntimeCapabilities, RuntimeType
from maas_runtime.worker_metrics import WorkerMetrics
from inference_worker.cache_gc import ModelCacheGC
from inference_worker.handler import InferenceTaskHandler
from inference_worker.openai_server import OpenAIServer
from inference_worker.settings import InferenceSettings
from inference_worker.state import WorkerState

logger = logging.getLogger(__name__)


def _runtime_config(settings: InferenceSettings) -> RuntimeConfig:
    return RuntimeConfig(
        hub_url=settings.hub_url, runtime_type=RuntimeType.MODEL_INFERENCE_WORKER.value,
        node_id=settings.node_id, tenant_id=settings.tenant_id,
        bootstrap_token=settings.bootstrap_token)


def _capabilities() -> RuntimeCapabilities:
    """声明可承接的推理后端，供 serving 按 engine 路由。"""
    return RuntimeCapabilities(backends=["vllm", "transformers", "llama-cpp", "dry-run"])


async def main() -> None:
    """启动推理运行时并常驻（复用 serving hub 通道）。"""
    settings = InferenceSettings()
    logger.info("[INFER INIT] nodeId=%s hubUrl=%s backend=%s device=%s dryRun=%s cache=%s",
                settings.node_id, settings.hub_url, settings.backend, settings.device,
                settings.dry_run, settings.models_cache)
    # 常驻 HTTP 服务：容器启动即提供健康探针，模型未加载时 /v1/* 返回 503
    metrics = WorkerMetrics(settings.node_id, RuntimeType.MODEL_INFERENCE_WORKER.value)
    state = WorkerState(metrics)
    qos = QosClient(
        base_url=settings.gpu_qos_uri, tenant_id=settings.tenant_id,
        worker_id=settings.node_id, internal_token=os.getenv("MAAS_INTERNAL_TOKEN", ""),
        enabled=settings.gpu_qos_enabled, ttl_seconds=settings.gpu_qos_ttl_s,
        heartbeat_seconds=settings.gpu_qos_heartbeat_s)
    scope = QosScope(node_id=settings.node_id)
    server = OpenAIServer(state, settings.default_port, qos=qos, scope=scope,
                          priority=settings.gpu_qos_priority,
                          deadline_ms=settings.gpu_qos_deadline_ms)
    server.start()
    logger.info("[INFER HEALTH] listening port=%s endpoints=/healthz/live,/healthz/ready,/healthz/startup",
                server.port)
    connector = RuntimeConnector(_runtime_config(settings))
    connector.set_capabilities_provider(_capabilities)
    start_health_server(name="inference-worker")
    telemetry = (GpuTelemetryClient(
        settings.gpu_governor_uri, settings.tenant_id, settings.node_id,
        os.getenv("MAAS_COMPONENT_ID", settings.node_id),
        os.getenv("MAAS_INTERNAL_TOKEN", ""))
        if settings.gpu_telemetry_enabled else None)
    handler = InferenceTaskHandler(connector, settings, server, metrics=metrics,
                                   telemetry=telemetry, qos=qos)
    await handler.ensure_worker_base_lease()
    connector.register_handler(RuntimeType.MODEL_INFERENCE_WORKER, handler)
    asyncio.create_task(_metrics_loop(state))
    if telemetry is not None:
        asyncio.create_task(_telemetry_loop(handler, settings.gpu_stats_interval_s))
    lease_stop = threading.Event()
    lease_thread = threading.Thread(
        target=_gpu_lease_heartbeat_thread,
        args=(handler, settings.gpu_lease_heartbeat_s, lease_stop),
        name="inference-gpu-lease", daemon=True)
    lease_thread.start()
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
        lease_stop.set()
        await handler.release_worker_base_lease()


async def _telemetry_loop(handler: InferenceTaskHandler, interval_s: int) -> None:
    """周期上报缓存/卸载快照。"""
    while True:
        try:
            await asyncio.to_thread(handler.report_worker_stats)
        except Exception:  # noqa: BLE001 - 遥测失败不影响推理
            logger.warning("[GPU TELEMETRY] stats report failed", exc_info=True)
        await asyncio.sleep(max(15, int(interval_s)))


async def _metrics_loop(state: WorkerState) -> None:
    """Phase 0：定期刷新 idle/显存指标；不触发任何卸载。"""
    while True:
        await asyncio.sleep(5)
        try:
            state.publish_metrics()
        except Exception:  # noqa: BLE001 - 指标失败不影响主流程
            logger.debug("[WORKER METRICS] refresh failed", exc_info=True)


def _gpu_lease_heartbeat_thread(handler: InferenceTaskHandler, interval_s: int,
                                stop: threading.Event) -> None:
    """独立线程续租；vLLM 加载期间也不受事件循环阻塞。"""
    while not stop.wait(max(10, int(interval_s))):
        try:
            handler.heartbeat_gpu_lease_sync()
        except Exception:  # noqa: BLE001 - TTL 兜底
            logger.warning("[INFER GPU LEASE] heartbeat failed", exc_info=True)


async def _cache_gc_loop(gc: ModelCacheGC, interval_s: int) -> None:
    """启动后延迟 5 分钟执行，之后按配置周期 GC。"""
    await asyncio.sleep(300)
    while True:
        try:
            await asyncio.to_thread(gc.run_once)
        except Exception:  # noqa: BLE001 - GC 失败不影响推理
            logger.exception("[MODEL CACHE GC] failed")
        await asyncio.sleep(max(300, interval_s))


if __name__ == "__main__":
    logging.basicConfig(
        level=os.environ.get("MAAS_LOG_LEVEL", "INFO").upper(),
        format="%(asctime)s %(levelname)s %(name)s:%(lineno)d %(message)s")
    asyncio.run(main())
