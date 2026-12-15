# AI-MaaS - AI Model as a Service Platform
# Copyright (c) 2026 清如许 <solomonxu@163.com>
# SPDX-License-Identifier: Apache-2.0

"""子进程日志 tail 与错误翻译单测。"""

from __future__ import annotations

import asyncio

from inference_worker.backends.vllm_backend import _normalize_text
from inference_worker.handler import _load_error_message
from inference_worker.log_tailer import _level_of, _should_forward, tail_child_logs
from maas_runtime.protocol import WsPayloads


class _FakeConnector:
    def __init__(self) -> None:
        self.logs: list[tuple[str, str, str]] = []

    async def report_log(self, task_id, level, message):
        self.logs.append((task_id, level, message))


def test_should_forward_filters_worker_logs_and_blank_lines() -> None:
    assert not _should_forward("")
    assert not _should_forward("INFO inference_worker.handler: lifecycle")
    assert _should_forward("INFO 10-20 vllm.engine: loading weights")


def test_level_of_maps_warning_and_critical() -> None:
    assert _level_of("WARNING slow") == "WARN"
    assert _level_of("CRITICAL boom") == "ERROR"
    assert _level_of("plain") == "INFO"


def test_tail_child_logs_forwards_only_new_lines(tmp_path) -> None:
    log_file = tmp_path / "worker.log"
    log_file.write_text("old line\n", encoding="utf-8")
    connector = _FakeConnector()

    async def scenario() -> None:
        task = asyncio.create_task(tail_child_logs(log_file, connector, "ep1", 0.05))
        await asyncio.sleep(0.1)
        with log_file.open("a", encoding="utf-8") as handle:
            handle.write("INFO vllm child ready\n")
            handle.write("ERROR inference_worker.handler: duplicate\n")
        await asyncio.sleep(0.3)
        task.cancel()
        try:
            await task
        except asyncio.CancelledError:
            pass

    asyncio.run(scenario())
    assert len(connector.logs) == 1
    assert connector.logs[0][0:2] == ("ep1", "INFO")
    assert connector.logs[0][2].endswith("INFO vllm child ready")


def test_load_error_message_for_kv_cache() -> None:
    spec = WsPayloads.ServeSpec(modelUri="deepseek-6.7b", engine="vllm", port=8000,
                                maxModelLen=16384)
    message = _load_error_message(
        RuntimeError("No available memory for the cache blocks"), spec)
    assert "显存预算不足" in message
    assert "context=16384" in message
    assert "gpuMemoryUtil=auto" in message



def test_normalize_byte_level_text() -> None:
    assert _normalize_text("defĠadd(a,b):ĊĠĠreturnĠa+b") == "def add(a,b):\n  return a+b"
