# AI-MaaS - AI Model as a Service Platform
# Copyright (c) 2026 清如许 <solomonxu@163.com>
# SPDX-License-Identifier: Apache-2.0

"""inference-worker 空闲卸载单测（M2-②a）：超阈值卸载、禁用不卸载、空闲秒数。"""

from __future__ import annotations

import asyncio

from maas_runtime.connector import TaskContext
from maas_runtime.protocol import RuntimeType
from inference_worker.handler import InferenceTaskHandler
from inference_worker.openai_server import OpenAIServer
from inference_worker.settings import InferenceSettings
from inference_worker.state import WorkerState


class _FakeConnector:
    def __init__(self) -> None:
        self.acks: list[tuple] = []
        self.logs: list[tuple] = []

    async def report_ack(self, task_id, accepted, reason=None):
        self.acks.append((task_id, accepted))

    async def report_progress(self, task_id, phase, progress, **kw):
        pass

    async def report_result(self, task_id, status, **kw):
        pass

    async def report_error(self, task_id, code, message, detail=None):
        pass

    async def report_log(self, task_id, level, message, seq=None):
        self.logs.append((task_id, level, message))


def _ctx(task_id: str) -> TaskContext:
    return TaskContext(task_id=task_id, component=RuntimeType.MODEL_INFERENCE_WORKER,
                       spec={"modelUri": "s3://maas-models/base/1/main/",
                             "engine": "transformers", "backend": "transformers",
                             "device": "dry-run", "dryRun": True, "port": 8000},
                       timeout_seconds=60)


def _handler(settings: InferenceSettings) -> tuple[InferenceTaskHandler, OpenAIServer, _FakeConnector]:
    connector = _FakeConnector()
    server = OpenAIServer(WorkerState(), 0)
    server.start()
    return InferenceTaskHandler(connector, settings, server), server, connector


def test_idle_unload_after_ttl() -> None:
    async def scenario() -> None:
        settings = InferenceSettings(dry_run=True, _env_file=None)
        handler, server, connector = _handler(settings)
        handler.set_idle_ttl(0.2)
        try:
            await handler.on_assign(_ctx("t-idle"))
            # 等待加载完成
            for _ in range(30):
                if server.state.model_loaded:
                    break
                await asyncio.sleep(0.1)
            assert server.state.model_loaded is True
            # 等待空闲监视触发卸载（interval 最小 1s）
            for _ in range(40):
                if not server.state.model_loaded:
                    break
                await asyncio.sleep(0.1)
            assert server.state.model_loaded is False
            assert any("空闲" in m for _, _, m in connector.logs)
            # cold 上报：在途清空 → NODE_STATUS.tasks 为空，scheduler 可据此释放
            assert handler.running_tasks() == []
            assert handler.node_status_tasks() == []
        finally:
            server.stop()

    asyncio.run(scenario())


def test_idle_unload_skips_inflight_requests() -> None:
    async def scenario() -> None:
        settings = InferenceSettings(dry_run=True, _env_file=None)
        handler, server, _ = _handler(settings)
        handler.set_idle_ttl(0.2)
        try:
            await handler.on_assign(_ctx("t-inflight"))
            for _ in range(30):
                if server.state.model_loaded:
                    break
                await asyncio.sleep(0.1)
            assert server.state.model_loaded is True
            server.state.request_started()
            await asyncio.sleep(1.5)
            assert server.state.model_loaded is True  # 有在途请求，不得卸载
            assert server.state.inflight_requests == 1
            server.state.request_finished()
            for _ in range(40):
                if not server.state.model_loaded:
                    break
                await asyncio.sleep(0.1)
            assert server.state.model_loaded is False
        finally:
            server.stop()

    asyncio.run(scenario())


def test_disabled_when_ttl_zero() -> None:
    async def scenario() -> None:
        settings = InferenceSettings(dry_run=True, _env_file=None)
        handler, server, _ = _handler(settings)
        handler.set_idle_ttl(0)
        try:
            await handler.on_assign(_ctx("t-noidle"))
            for _ in range(30):
                if server.state.model_loaded:
                    break
                await asyncio.sleep(0.1)
            assert server.state.model_loaded is True
            await asyncio.sleep(1.3)
            assert server.state.model_loaded is True  # 未启用空闲卸载
        finally:
            server.stop()

    asyncio.run(scenario())


def test_state_idle_seconds() -> None:
    state = WorkerState()
    state.touch()
    assert state.idle_seconds() < 1.0
    state.mark_unloaded("x")
    assert state.model_loaded is False
