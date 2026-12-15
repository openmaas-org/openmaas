# AI-MaaS - AI Model as a Service Platform
# Copyright (c) 2026 清如许 <solomonxu@163.com>
# SPDX-License-Identifier: Apache-2.0

"""RuntimeConnector 的任务分发与上报单测（注入假连接，不依赖真实网络）。

覆盖：TASK_ASSIGN/TASK_CANCEL 分发、AUTH_ACK 后 NODE_REGISTER 对账、
report_result/error 的字段约定。
"""

from __future__ import annotations

import asyncio
import json

from maas_runtime.config import RuntimeConfig
from maas_runtime.connector import RuntimeConnector, TaskContext
from maas_runtime.protocol import ErrorCode, MessageType, RunningTask, RuntimeType


class _FakeWs:
    """记录所有出站帧的假 WebSocket。"""

    def __init__(self) -> None:
        self.sent: list[dict] = []

    async def send(self, data: str) -> None:
        self.sent.append(json.loads(data))


class _FakeHandler:
    """记录回调的假任务处理器。"""

    def __init__(self) -> None:
        self.assigned: list[TaskContext] = []
        self.cancelled: list[tuple[str, str]] = []

    async def on_assign(self, ctx: TaskContext) -> None:
        self.assigned.append(ctx)

    async def on_cancel(self, task_id: str, reason: str) -> None:
        self.cancelled.append((task_id, reason))

    def running_tasks(self) -> list[RunningTask]:
        return [RunningTask(taskId="t-run", status="running", progress=10)]


def _config() -> RuntimeConfig:
    return RuntimeConfig(hub_url="ws://unused", runtime_type="model-puller",
                         node_id="n1", tenant_id=0, bootstrap_token="tok")


def _wire(msg_type: str, **kw) -> str:
    base = {"type": msg_type, "msgId": "m-" + msg_type, "runtimeType": "model-puller",
            "nodeId": "n1", "tenantId": 0, "timestamp": 1}
    base.update(kw)
    return json.dumps(base)


def test_dispatch_assign_and_cancel() -> None:
    async def scenario() -> None:
        connector = RuntimeConnector(_config())
        connector._ws = _FakeWs()  # 注入假连接，避免真实网络
        handler = _FakeHandler()
        connector.register_handler(RuntimeType.MODEL_PULLER, handler)

        await connector._on_message(_wire(
            "TASK_ASSIGN", taskId="t1",
            payload={"component": "model-puller", "timeoutSeconds": 60,
                     "spec": {"source": "hf", "repoId": "r", "targetUri": "s3://b/k/"}}))
        assert handler.assigned[0].task_id == "t1"
        assert handler.assigned[0].timeout_seconds == 60
        assert handler.assigned[0].tenant_id == 0

        await connector._on_message(_wire("TASK_CANCEL", taskId="t1",
                                          payload={"reason": "stop"}))
        assert handler.cancelled == [("t1", "stop")]

    asyncio.run(scenario())


def test_task_assign_carries_envelope_tenant() -> None:
    async def scenario() -> None:
        connector = RuntimeConnector(_config())
        connector._ws = _FakeWs()
        handler = _FakeHandler()
        connector.register_handler(RuntimeType.MODEL_PULLER, handler)
        await connector._on_message(_wire(
            "TASK_ASSIGN", taskId="t-tenant", tenantId=7,
            payload={"component": "model-puller", "timeoutSeconds": 60,
                     "spec": {"source": "hf", "repoId": "r", "targetUri": "s3://b/k/"}}))
        assert handler.assigned[0].tenant_id == 7

    asyncio.run(scenario())


def test_auth_ack_registers_node_and_reports_result() -> None:
    async def scenario() -> None:
        connector = RuntimeConnector(_config())
        ws = _FakeWs()
        connector._ws = ws
        connector.register_handler(RuntimeType.MODEL_PULLER, _FakeHandler())

        await connector._on_message(_wire(
            "AUTH_ACK", payload={"ok": True, "heartbeatIntervalSeconds": 15}))
        registers = [m for m in ws.sent if m["type"] == MessageType.NODE_REGISTER.value]
        assert registers, "AUTH_ACK 后应上报 NODE_REGISTER"
        assert registers[0]["payload"]["runningTasks"][0]["taskId"] == "t-run"
        assert connector._heartbeat_interval == 15

        await connector.report_result("t1", "cancelled")
        result = [m for m in ws.sent if m["type"] == MessageType.TASK_RESULT.value][0]
        assert result["payload"]["status"] == "cancelled"

        await connector.report_error("t1", ErrorCode.MODEL_DOWNLOAD_FAILED, "boom", detail="d1")
        error = [m for m in ws.sent if m["type"] == MessageType.TASK_ERROR.value][0]
        assert error["payload"]["detail"] == "d1"
        assert error["payload"]["retryable"] is True

    asyncio.run(scenario())


def test_node_status_reports_gpu_tasks() -> None:
    """心跳附带 NODE_STATUS.tasks（handler 实现 node_status_tasks 时）。"""
    async def scenario() -> None:
        connector = RuntimeConnector(_config())
        ws = _FakeWs()
        connector._ws = ws

        class _GpuHandler(_FakeHandler):
            def node_status_tasks(self) -> list:
                from maas_runtime.protocol import WsPayloads
                return [WsPayloads.GpuTaskUsage(
                    taskId="t1", runtimeType=RuntimeType.MODEL_TRAINER, gpuIndex=0,
                    vramUsedBytes=123456, lastActiveAt="2026-09-29T00:00:00Z")]

        connector.register_handler(RuntimeType.MODEL_PULLER, _GpuHandler())
        connector._auth_event.set()
        await connector._send_node_status()

        msgs = [m for m in ws.sent if m["type"] == MessageType.NODE_STATUS.value]
        assert msgs and msgs[0]["payload"]["status"] == "busy"
        assert msgs[0]["payload"]["tasks"][0]["gpuIndex"] == 0
        assert msgs[0]["payload"]["tasks"][0]["vramUsedBytes"] == 123456

    asyncio.run(scenario())


def test_node_status_without_handler_tasks_is_online() -> None:
    async def scenario() -> None:
        connector = RuntimeConnector(_config())
        ws = _FakeWs()
        connector._ws = ws
        connector.register_handler(RuntimeType.MODEL_PULLER, _FakeHandler())
        connector._auth_event.set()
        await connector._send_node_status()
        msgs = [m for m in ws.sent if m["type"] == MessageType.NODE_STATUS.value]
        assert msgs and msgs[0]["payload"]["status"] == "online"
        assert msgs[0]["payload"]["tasks"] == []

    asyncio.run(scenario())
