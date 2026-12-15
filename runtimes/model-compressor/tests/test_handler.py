# AI-MaaS - AI Model as a Service Platform
# Copyright (c) 2026 清如许 <solomonxu@163.com>
# SPDX-License-Identifier: Apache-2.0

"""CompressTaskHandler dry-run 单测：进度上报与占位产物写入。"""

from __future__ import annotations

import asyncio

import pytest

from maas_runtime.connector import TaskContext
from maas_runtime.protocol import RuntimeType
from model_compressor.handler import CompressTaskHandler, HostMemoryError, _ensure_host_capacity
from model_compressor.settings import CompressorSettings


class _FakeConnector:
    def __init__(self) -> None:
        self.acks: list[tuple] = []
        self.progress: list[int] = []
        self.results: list[dict] = []
        self.errors: list[tuple] = []

    async def report_ack(self, task_id, accepted, reason=None):
        self.acks.append((task_id, accepted))

    async def report_progress(self, task_id, phase, progress, **kw):
        self.progress.append(progress)

    async def report_result(self, task_id, status, **kw):
        self.results.append({"status": status, **kw})

    async def report_error(self, task_id, code, message, detail=None):
        self.errors.append((code, message))


class _FakeStorage:
    def __init__(self) -> None:
        self.objects: dict[str, bytes] = {}

    def ensure_bucket(self, bucket: str) -> None:
        pass

    def put_bytes(self, bucket: str, object_name: str, data: bytes, content_type="application/json") -> str:
        self.objects[f"{bucket}/{object_name}"] = data
        return f"s3://{bucket}/{object_name}"


def _ctx(task_id: str) -> TaskContext:
    spec = {
        "sourceUri": "s3://maas-models/base-models/tenant-0/1/main/",
        "method": "awq",
        "targetQuant": "int4",
        "calibrationUri": "s3://maas-datasets/datasets/tenant-0/2/v1/data.jsonl",
        "outputUri": "s3://maas-artifacts/compress/tenant-0/1/",
        "config": {"bits": 4, "groupSize": 128},
    }
    return TaskContext(task_id=task_id, component=RuntimeType.MODEL_COMPRESSOR, spec=spec,
                       timeout_seconds=60)


def test_dry_run_reports_progress_and_output() -> None:
    async def scenario() -> None:
        connector = _FakeConnector()
        storage = _FakeStorage()
        settings = CompressorSettings(dry_run=True, dry_run_steps=3,
                                       dry_run_step_seconds=0.0, _env_file=None)
        handler = CompressTaskHandler(connector, settings, storage)

        await handler.on_assign(_ctx("2001"))
        await asyncio.sleep(0.05)  # 等待后台执行完成

        assert connector.acks == [("2001", True)]
        assert connector.progress == [33, 66, 100]
        assert connector.results and connector.results[0]["status"] == "succeeded"
        assert connector.results[0]["output_uri"].startswith("s3://maas-artifacts/compress/tenant-0/1/")
        assert connector.results[0]["output_uri"].endswith("quantized_model.json")
        assert any("quantized_model.json" in key for key in storage.objects)
        assert connector.errors == []

    asyncio.run(scenario())


def test_memory_guard_rejects_insufficient_host(monkeypatch) -> None:
    """大模型加载前内存不足时应 fail-fast，而不是进入 OOM。"""
    import model_compressor.handler as handler_module

    monkeypatch.setattr(handler_module, "_read_meminfo", lambda: {"MemAvailable": 1024 ** 3})
    monkeypatch.setattr(handler_module, "_read_cgroup_memory", lambda: None)
    settings = CompressorSettings(memory_guard_enabled=True, host_memory_factor=1.2,
                                   host_memory_reserve_mb=4096, _env_file=None)
    with pytest.raises(HostMemoryError):
        _ensure_host_capacity(8 * 1024 ** 3, settings)
