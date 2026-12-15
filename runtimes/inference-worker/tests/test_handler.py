# AI-MaaS - AI Model as a Service Platform
# Copyright (c) 2026 清如许 <solomonxu@163.com>
# SPDX-License-Identifier: Apache-2.0

"""handler 单测：dry-run 下发成功（含 ready 置位）、非 dry-run 缺 adapter 明确报错。"""

from __future__ import annotations

import asyncio

from maas_runtime.connector import TaskContext
from maas_runtime.protocol import ErrorCode, RuntimeType, WsPayloads
from inference_worker.handler import InferenceTaskHandler, _lease_required_mb
from inference_worker.openai_server import OpenAIServer
from inference_worker.settings import InferenceSettings
from inference_worker.state import WorkerState


class _FakeConnector:
    def __init__(self) -> None:
        self.acks: list[tuple] = []
        self.results: list[dict] = []
        self.errors: list[tuple] = []

    async def report_ack(self, task_id, accepted, reason=None):
        self.acks.append((task_id, accepted))

    async def report_progress(self, task_id, phase, progress, **kw):
        pass

    async def report_result(self, task_id, status, **kw):
        self.results.append({"status": status, **kw})

    async def report_error(self, task_id, code, message, detail=None):
        self.errors.append((code, message))


def _ctx(task_id: str, spec: dict) -> TaskContext:
    return TaskContext(task_id=task_id, component=RuntimeType.MODEL_INFERENCE_WORKER,
                       spec=spec, timeout_seconds=60)


def test_dry_run_assign_succeeds() -> None:
    async def scenario() -> None:
        connector = _FakeConnector()
        settings = InferenceSettings(dry_run=True, advertise_host="127.0.0.1",
                                     advertise_port=18010, _env_file=None)
        server = OpenAIServer(WorkerState(), 0)
        server.start()
        handler = InferenceTaskHandler(connector, settings, server)
        spec = {"modelUri": "s3://maas-models/base/1/main/", "engine": "transformers",
                "backend": "transformers", "endpointId": "ep1", "loraName": "demo-lora",
                "loraUri": "s3://maas-models/lora/1/", "port": 8000}
        try:
            await handler.on_assign(_ctx("t-dry", spec))
            await asyncio.sleep(0.2)
            assert connector.acks == [("t-dry", True)]
            assert connector.results and connector.results[0]["status"] == "succeeded"
            assert connector.results[0]["metrics"]["dryRun"] is True
            assert connector.results[0]["output_uri"] == "http://127.0.0.1:18010/v1"
            assert server.state.model_loaded is True
            usages = handler.node_status_tasks()
            assert len(usages) == 1
            assert usages[0].taskId == "t-dry"
            assert usages[0].gpuIndex >= 0
            assert usages[0].lastActiveAt
            await handler.on_cancel("t-dry", "test")
            assert server.state.model_loaded is False
            assert connector.results[-1]["status"] == "cancelled"
        finally:
            server.stop()

    asyncio.run(scenario())


def test_llamacpp_device_resolution_does_not_require_torch() -> None:
    settings = InferenceSettings(dry_run=False, device="auto", _env_file=None)
    handler = InferenceTaskHandler(_FakeConnector(), settings, None)  # type: ignore[arg-type]
    spec = WsPayloads.ServeSpec(modelUri="model.gguf", engine="llama-cpp",
                                backend="llama-cpp", port=8000, device="rocm")

    assert handler._resolve_device(spec) == ("cuda:0", False)


def test_missing_lora_reports_error(tmp_path) -> None:
    base_dir = tmp_path / "base"
    base_dir.mkdir()
    (base_dir / "config.json").write_text("{}", encoding="utf-8")

    async def scenario() -> None:
        connector = _FakeConnector()
        settings = InferenceSettings(dry_run=False, device="cpu", _env_file=None)
        server = OpenAIServer(WorkerState(), 0)
        server.start()
        handler = InferenceTaskHandler(connector, settings, server)
        spec = {"modelUri": str(base_dir), "engine": "transformers",
                "backend": "transformers",
                "endpointId": "ep2", "loraName": "missing",
                "loraUri": str(tmp_path / "does-not-exist-lora"), "port": 8000}
        try:
            await handler.on_assign(_ctx("t-err", spec))
            await asyncio.sleep(0.3)
            assert connector.errors and connector.errors[0][0] == ErrorCode.INFERENCE_LOAD_FAILED
            assert server.state.model_loaded is False
        finally:
            server.stop()

    asyncio.run(scenario())

def test_worker_stats_reports_cache_and_residency() -> None:
    """遥测快照应包含缓存计数与驻留状态。"""
    class _Telemetry:
        def __init__(self) -> None:
            self.stats = None

        def report_stats(self, stats):
            self.stats = stats
            return True

        def record_event(self, *args, **kwargs):
            return True

    telemetry = _Telemetry()
    settings = InferenceSettings(dry_run=True, _env_file=None)
    handler = InferenceTaskHandler(_FakeConnector(), settings, None,
                                   telemetry=telemetry)  # type: ignore[arg-type]
    handler.report_worker_stats()
    assert telemetry.stats["resident_endpoints"] == 0
    assert telemetry.stats["cache_hits"] >= 0
    assert telemetry.stats["idle_unloads"] == 0

def test_llamacpp_budget_estimates_from_local_model(tmp_path) -> None:
    """llama.cpp/GGUF 无 gpuMemoryUtil 时按本地模型体积估算租约。"""
    model = tmp_path / "model.gguf"
    model.write_bytes(b"x" * (10 * 1024 * 1024))
    settings = InferenceSettings(dry_run=False, _env_file=None)
    spec = WsPayloads.ServeSpec(modelUri=str(model), engine="llama-cpp",
                                backend="llama-cpp", port=8000)
    assert _lease_required_mb(spec, settings, str(model)) == 2060
