# AI-MaaS - AI Model as a Service Platform
# Copyright (c) 2026 清如许 <solomonxu@163.com>
# SPDX-License-Identifier: Apache-2.0

"""WS 连接发送串行化与并发安全测试。"""

from __future__ import annotations

import asyncio
import json

from maas_runtime.config import RuntimeConfig
from maas_runtime.connector import RuntimeConnector
from maas_runtime.protocol import RuntimeType


class FakeWs:
    """记录发送帧；标志并发写入以避免帧交叉。"""

    def __init__(self) -> None:
        self.frames: list[dict] = []
        self.concurrent_violation = False
        self._busy = False

    async def send(self, data: str) -> None:
        if self._busy:
            self.concurrent_violation = True
        self._busy = True
        await asyncio.sleep(0.001)  # 模拟网络写入时窗
        self.frames.append(json.loads(data))
        self._busy = False


def _connector() -> RuntimeConnector:
    cfg = RuntimeConfig(hub_url="ws://localhost/ws", runtime_type="model-scanner",
                        node_id="n1", tenant_id=0, bootstrap_token="t")
    c = RuntimeConnector(cfg)
    c.register_handler(RuntimeType.MODEL_SCANNER, None)
    return c


def test_concurrent_sends_serialized():
    c = _connector()
    ws = FakeWs()
    c._ws = ws            # noqa: SLF001 - 测试注入
    c._auth_event.set()

    async def run() -> None:
        await asyncio.gather(*[
            c.report_progress(f"t{i}", "downloading", i, metrics={"i": i}) for i in range(20)
        ])

    asyncio.run(run())
    assert not ws.concurrent_violation, "并发写入未串行化"
    assert len(ws.frames) == 20
    assert all(f.get("type") == "TASK_PROGRESS" for f in ws.frames)


def test_send_after_disconnect_raises():
    c = _connector()
    c._ws = None
    c._auth_event.set()
    try:
        asyncio.run(c.report_progress("t1", "downloading", 1))
        raised = False
    except RuntimeError:
        raised = True
    assert raised
