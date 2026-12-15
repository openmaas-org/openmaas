# AI-MaaS - AI Model as a Service Platform
# Copyright (c) 2026 清如许 <solomonxu@163.com>
# SPDX-License-Identifier: Apache-2.0

"""node-agent 入口：连接管理面并常驻（注册/心跳/组件指令）。"""

from __future__ import annotations

import asyncio
import logging
import os
import time

from maas_runtime.config import RuntimeConfig
from maas_runtime.connector import RuntimeConnector
from maas_runtime.protocol import RuntimeType

from node_agent import collector
from node_agent.docker_manager import DockerManager
from node_agent.gpu_reporter import GpuReporterHandler
from node_agent.handler import NodeAgentHandler
from node_agent.job_reconciler import JobReconciler
from node_agent.log_store import LogStore
from node_agent.settings import NodeAgentSettings

logger = logging.getLogger(__name__)


def _runtime_config(settings: NodeAgentSettings) -> RuntimeConfig:
    node_id = collector.node_identity(settings)
    return RuntimeConfig(
        hub_url=settings.hub_url, runtime_type=RuntimeType.NODE_AGENT.value,
        node_id=node_id, tenant_id=settings.tenant_id,
        bootstrap_token=settings.bootstrap_token)


def _gpu_hub_url(settings: NodeAgentSettings) -> str:
    if settings.gpu_hub_url:
        return settings.gpu_hub_url
    return settings.hub_url.replace("/ws/node-agent", "/ws/gpu")


async def _run_gpu_reporter(settings: NodeAgentSettings) -> None:
    config = RuntimeConfig(
        hub_url=_gpu_hub_url(settings), runtime_type=RuntimeType.GPU_AGENT.value,
        node_id=collector.node_identity(settings), tenant_id=settings.tenant_id,
        bootstrap_token=settings.bootstrap_token)
    connector = RuntimeConnector(config)
    connector.register_handler(RuntimeType.GPU_AGENT, GpuReporterHandler(settings, DockerManager(settings, collector.detect_vendor(settings))))
    await connector.run_forever()


async def _reconcile_jobs(settings: NodeAgentSettings) -> None:
    """周期回收孤儿作业容器（对照控制面活跃作业）。"""
    reconciler = JobReconciler(settings, DockerManager(settings, collector.detect_vendor(settings)))
    interval = max(15, int(getattr(settings, "job_reconcile_interval", 60) or 60))
    while True:
        try:
            removed = await asyncio.to_thread(reconciler.reconcile)
            if removed:
                logger.warning("[JOB RECONCILE] removed %d orphan container(s)", removed)
        except Exception as ex:  # noqa: BLE001
            logger.warning("[JOB RECONCILE] error: %s", ex)
        await asyncio.sleep(interval)


async def main() -> None:
    """启动节点代理并常驻。"""
    settings = NodeAgentSettings()
    # 时区：优先 MAAS_TZ，其次 TZ，默认 Asia/Shanghai；设置后刷新进程时区（日志时间）
    tz_name = os.environ.get("MAAS_TZ") or os.environ.get("TZ") or settings.tz or "Asia/Shanghai"
    os.environ["TZ"] = tz_name
    settings.tz = tz_name
    try:
        time.tzset()
    except AttributeError:  # Windows 无 tzset
        pass
    logging.basicConfig(level=logging.INFO,
                        format="%(asctime)s %(levelname)s %(name)s %(message)s")
    vendor = collector.detect_vendor(settings)
    docker_manager = DockerManager(settings, vendor)
    log_store = LogStore(settings.log_dir, settings.log_retention_days)
    connector = RuntimeConnector(_runtime_config(settings))
    connector.register_handler(RuntimeType.NODE_AGENT,
                               NodeAgentHandler(settings, docker_manager, log_store, vendor))
    logger.info("[NODE AGENT] starting vendor=%s hub=%s gpu=%s",
                vendor, settings.hub_url, settings.gpu_enabled)
    tasks = [asyncio.create_task(connector.run_forever())]
    if settings.gpu_enabled:
        tasks.append(asyncio.create_task(_run_gpu_reporter(settings)))
    if getattr(settings, "job_reconcile", True):
        tasks.append(asyncio.create_task(_reconcile_jobs(settings)))
        logger.info("[NODE AGENT] job reconcile enabled interval=%ss",
                    getattr(settings, "job_reconcile_interval", 60))
    await asyncio.gather(*tasks)


if __name__ == "__main__":
    asyncio.run(main())
