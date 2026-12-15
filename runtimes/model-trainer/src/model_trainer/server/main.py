# AI-MaaS - AI Model as a Service Platform
# Copyright (c) 2026 清如许 <solomonxu@163.com>
# SPDX-License-Identifier: Apache-2.0

"""model-trainer 入口。"""

from __future__ import annotations

import asyncio
import logging
import os
import signal

from maas_runtime.config import RuntimeConfig
from maas_runtime.connector import RuntimeConnector
from maas_runtime.health import start_health_server
from maas_runtime.protocol import RuntimeType
from maas_runtime.storage import MinioStorage
from model_trainer.server.handler import TrainTaskHandler, install_signal_handlers
from maas_runtime.platform_settings import apply_env_defaults, fetch_settings
from model_trainer.config.settings import TrainerSettings

logger = logging.getLogger(__name__)


def _runtime_config(settings: TrainerSettings) -> RuntimeConfig:
    return RuntimeConfig(
        hub_url=settings.hub_url, runtime_type="model-trainer", node_id=settings.node_id,
        tenant_id=settings.tenant_id, bootstrap_token=settings.bootstrap_token,
        minio_endpoint=settings.minio_endpoint, minio_access_key=settings.minio_access_key,
        minio_secret_key=settings.minio_secret_key, minio_secure=settings.minio_secure)


def _apply_thread_limit() -> None:
    """按 MAAS_TORCH_THREADS 限制 torch 线程数（可选）。"""
    raw = os.environ.get("MAAS_TORCH_THREADS", "").strip()
    if not raw:
        return
    try:
        import torch  # noqa: PLC0415

        torch.set_num_threads(max(1, int(raw)))
    except Exception:  # noqa: BLE001
        pass


async def main() -> None:
    """启动训练器并常驻。"""
    _apply_thread_limit()
    settings = TrainerSettings()
    apply_env_defaults(fetch_settings(settings.admin_url, settings.tenant_id))
    logger.info(
        "[TRAINER INIT] nodeId=%s hubUrl=%s tenantId=%s dryRun=%s dryRunSteps=%s",
        settings.node_id, settings.hub_url, settings.tenant_id,
        settings.dry_run, settings.dry_run_steps)
    storage = MinioStorage(settings.minio_endpoint, settings.minio_access_key,
                           settings.minio_secret_key, settings.minio_secure)
    connector = RuntimeConnector(_runtime_config(settings))
    start_health_server(name="model-trainer")
    handler = TrainTaskHandler(connector, settings, storage)
    await handler.ensure_worker_base_lease()
    install_signal_handlers()   # SIGUSR1 保存并退出 / SIGUSR2 就地冻结（SIGTERM 见下方优雅退出）
    connector.register_handler(RuntimeType.MODEL_TRAINER, handler)
    asyncio.create_task(_gpu_lease_loop(handler, settings.gpu_lease_heartbeat_s))

    # 优雅退出：SIGTERM/SIGINT → 在途任务完成当前 step 后保存检查点再退出（30s 兜底强制退出）
    loop = asyncio.get_running_loop()

    def _shutdown() -> None:
        handler.request_shutdown()

        async def _wait_and_stop() -> None:
            deadline = loop.time() + 30
            while handler.running_tasks() and loop.time() < deadline:
                await asyncio.sleep(0.5)
            logger.info("[TRAINER SHUTDOWN] 在途任务已结束或超时，退出进程")
            loop.stop()

        loop.create_task(_wait_and_stop())

    for sig in (signal.SIGTERM, signal.SIGINT):
        try:
            loop.add_signal_handler(sig, _shutdown)
        except NotImplementedError:  # pragma: no cover - 非 POSIX 平台
            pass
    try:
        await connector.run_forever()
    finally:
        await handler.release_worker_base_lease()


async def _gpu_lease_loop(handler: TrainTaskHandler, interval_s: int) -> None:
    """后台续租训练基础租约。"""
    while True:
        await asyncio.sleep(max(10, int(interval_s)))
        try:
            await handler.heartbeat_gpu_lease()
        except Exception:  # noqa: BLE001 - TTL 兜底
            logger.warning("[TRAINER GPU LEASE] heartbeat failed", exc_info=True)


def run() -> None:
    """同步入口：配置日志并启动常驻运行时。"""
    import logging

    logging.basicConfig(
        level=os.environ.get("MAAS_LOG_LEVEL", "INFO").upper(),
        format="%(asctime)s %(levelname)s %(name)s:%(lineno)d %(message)s")
    asyncio.run(main())


if __name__ == "__main__":
    run()
