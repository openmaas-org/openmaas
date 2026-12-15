# AI-MaaS - AI Model as a Service Platform
# Copyright (c) 2026 清如许 <solomonxu@163.com>
# SPDX-License-Identifier: Apache-2.0

"""ServeTaskHandler 单测：dry-run 启动 OpenAI 兼容服务并验证 /health、/v1/chat/completions。"""

from __future__ import annotations

import asyncio
import json
import urllib.request

from maas_runtime.connector import TaskContext
from maas_runtime.protocol import RuntimeType
from maas_runtime.model_budget import estimate_model_budget_mb
from model_ollama_worker.handler import ServeTaskHandler
from model_ollama_worker.settings import ServerSettings


class _FakeConnector:
    def __init__(self) -> None:
        self.acks: list[tuple] = []
        self.results: list[dict] = []

    async def report_ack(self, task_id, accepted, reason=None):
        self.acks.append((task_id, accepted))

    async def report_progress(self, task_id, phase, progress, **kw):
        pass

    async def report_result(self, task_id, status, **kw):
        self.results.append({"status": status, **kw})

    async def report_error(self, task_id, code, message, detail=None):
        pass


def test_dry_run_serves_openai_compatible() -> None:
    async def scenario() -> None:
        connector = _FakeConnector()
        settings = ServerSettings(mode="dry_run", advertise_host="localhost", _env_file=None)
        handler = ServeTaskHandler(connector, settings)
        ctx = TaskContext(
            task_id="2001", component=RuntimeType.OLLAMA_WORKER,
            spec={"modelUri": "s3://maas-artifacts/x/", "engine": "vllm", "port": 18099},
            timeout_seconds=60)

        await handler.on_assign(ctx)
        await asyncio.sleep(0.2)

        assert connector.acks == [("2001", True)]
        assert connector.results and connector.results[0]["status"] == "succeeded"
        endpoint = connector.results[0]["metrics"]["endpointUrl"]
        base = endpoint.replace("/v1", "")

        with urllib.request.urlopen(f"{base}/health", timeout=3) as resp:
            assert json.load(resp)["status"] == "ok"

        req = urllib.request.Request(f"{base}/v1/chat/completions",
                                     data=json.dumps({"messages": [{"role": "user", "content": "hi"}]}).encode(),
                                     headers={"Content-Type": "application/json"})
        with urllib.request.urlopen(req, timeout=3) as resp:
            body = json.load(resp)
            assert body["object"] == "chat.completion"
            assert body["choices"][0]["message"]["content"] == "[dry-run] inference ok"

        stream_req = urllib.request.Request(
            f"{base}/v1/chat/completions",
            data=json.dumps({"messages": [{"role": "user", "content": "hi"}],
                             "stream": True}).encode(),
            headers={"Content-Type": "application/json"})
        with urllib.request.urlopen(stream_req, timeout=3) as resp:
            lines = [line.decode().strip() for line in resp if line.strip()]
        assert any(line.startswith("data: {") for line in lines)
        assert "data: [DONE]" in lines

        await handler.on_cancel("2001", "test")

    asyncio.run(scenario())


def test_guard_unloads_unmanaged_ollama_models() -> None:
    """巡检应卸载未经 Ollama worker 登记的模型，并上报 guard 事件。"""
    class _Guard:
        def __init__(self) -> None:
            self.unloaded: list[str] = []

        def loaded_models(self) -> list[str]:
            return ["maas-good:latest", "maas-bad:latest"]

        def unload_model(self, name: str) -> None:
            self.unloaded.append(name)

    class _Telemetry:
        def __init__(self) -> None:
            self.events: list[tuple] = []

        def record_event(self, event_type, reason, detail=None, device_index=None,
                         tenant_id=None):
            self.events.append((event_type, reason, detail, tenant_id))
            return True

        def report_stats(self, stats):
            return True

    async def scenario() -> None:
        settings = ServerSettings(mode="real", ollama_guard_grace_checks=1,
                                  gpu_telemetry_enabled=False, _env_file=None)
        handler = ServeTaskHandler(_FakeConnector(), settings)
        guard = _Guard()
        telemetry = _Telemetry()
        handler._ollama_guard = guard  # type: ignore[assignment]
        handler._telemetry = telemetry  # type: ignore[assignment]
        handler._ollama_models["good"] = "maas-good"
        await handler.guard_ollama_models()
        assert guard.unloaded == ["maas-bad:latest"]
        assert telemetry.events[0][0] == "guard_unload"
        assert telemetry.events[0][2]["model"] == "maas-bad"

    asyncio.run(scenario())

def test_estimate_model_budget_from_local_files(tmp_path) -> None:
    """自动预算按模型体积估算；无本地文件时回退默认值。"""
    (tmp_path / "model.bin").write_bytes(b"x" * (10 * 1024 * 1024))
    assert estimate_model_budget_mb(str(tmp_path), default_mb=8192) == 1036
    assert estimate_model_budget_mb("/tmp/does-not-exist-maas", default_mb=4096) == 4096

def test_idle_ttl_zero_disables_endpoint_override() -> None:
    """serveSpec idleTtlSeconds=0 必须禁用 idle watcher，而不是回退 settings 默认值。"""
    async def scenario() -> None:
        settings = ServerSettings(mode="dry_run", ollama_idle_ttl_s=300,
                                  advertise_host="localhost", _env_file=None)
        handler = ServeTaskHandler(_FakeConnector(), settings)
        ctx = TaskContext(
            task_id="2002", component=RuntimeType.OLLAMA_WORKER,
            spec={"modelUri": "s3://maas-artifacts/x/", "engine": "ollama",
                  "port": 18098, "idleTtlSeconds": 0},
            timeout_seconds=60)
        await handler.on_assign(ctx)
        await asyncio.sleep(0.2)
        assert handler._idle_ttl_s == 0
        await handler.on_cancel("2002", "test")

    asyncio.run(scenario())

def test_task_tenant_is_kept_for_events_and_cleared_on_cancel() -> None:
    """on_assign 记录任务租户，取消后清理；供 idle/guard 事件归属使用。"""
    async def scenario() -> None:
        settings = ServerSettings(mode="dry_run", advertise_host="localhost", _env_file=None)
        handler = ServeTaskHandler(_FakeConnector(), settings)
        ctx = TaskContext(
            task_id="2003", component=RuntimeType.OLLAMA_WORKER,
            spec={"modelUri": "s3://maas-artifacts/x/", "engine": "ollama", "port": 18097},
            timeout_seconds=60, tenant_id=7)
        await handler.on_assign(ctx)
        await asyncio.sleep(0.2)
        assert handler._task_tenants["2003"] == 7
        await handler.on_cancel("2003", "test")
        assert "2003" not in handler._task_tenants

    asyncio.run(scenario())
