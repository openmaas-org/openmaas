"""GPU QoS 共享 SDK：demand 作用域、兼容入口与安全点让出。"""

from __future__ import annotations

import pytest

from maas_runtime.gpu_qos import GpuQosClient
from maas_runtime.qos import QosClient, QosScope, YieldGate


def test_generic_demand_payload_and_scope(monkeypatch) -> None:
    client = QosClient("http://qos", tenant_id=0, worker_id="worker-1")
    captured = {}

    def fake_json(method, path, body):
        captured.update(method=method, path=path, body=body)
        return {"id": "d1", "qosClass": "INTERACTIVE"}

    monkeypatch.setattr(client, "_json", fake_json)
    demand = client.begin(
        "translation:1", "translation-llm-worker",
        scope=QosScope(node_id="gpu-01", device_index=0, pool="rocm"),
        priority=10, deadline_ms=30_000, reason="user-request")
    assert demand is not None
    assert demand.id == "d1"
    assert captured["path"] == "/internal/gpu/qos/demands"
    assert captured["body"]["qosClass"] == "INTERACTIVE"
    assert captured["body"]["nodeId"] == "gpu-01"
    assert captured["body"]["deviceIndex"] == 0
    assert captured["body"]["pool"] == "rocm"
    assert captured["body"]["priority"] == 10
    assert captured["body"]["deadlineMs"] == 30_000


def test_active_scope_query_and_cache(monkeypatch) -> None:
    client = QosClient("http://qos")
    paths = []

    def fake_json(method, path, body):
        paths.append(path)
        return {"active": True}

    monkeypatch.setattr(client, "_json", fake_json)
    scope = QosScope(node_id="gpu-01", device_index=0)
    assert client.active(scope=scope) is True
    assert client.active(scope=scope) is True
    assert len(paths) == 1
    assert "nodeId=gpu-01" in paths[0]
    assert "deviceIndex=0" in paths[0]


def test_hold_releases_demand(monkeypatch) -> None:
    client = QosClient("http://qos")
    calls = []

    def fake_begin(*args, **kwargs):
        calls.append("begin")
        return type("D", (), {"id": "d1", "task_id": "t1"})()

    def fake_release(demand):
        calls.append("release")

    monkeypatch.setattr(client, "begin", fake_begin)
    monkeypatch.setattr(client, "release", fake_release)
    with client.hold("t1", "translation-llm-worker") as demand:
        assert demand is not None
    assert calls == ["begin", "release"]


class _FakeActive:
    def __init__(self) -> None:
        self.calls = 0

    def active(self, qos_class="INTERACTIVE", scope=None) -> bool:
        self.calls += 1
        return self.calls == 1


def test_yield_gate_yields_and_resumes() -> None:
    events = []
    gate = YieldGate(
        _FakeActive(), "imagegen-worker", max_yield_s=1, poll_s=0.01,
        on_yield=lambda p: events.append(("yield", p)),
        on_resume=lambda p: events.append(("resume", p)),
    )
    assert gate.checkpoint(progress=10) is True
    assert events == [("yield", 10), ("resume", 10)]
    assert gate.yielding is False


def test_old_client_alias_still_works(monkeypatch) -> None:
    client = GpuQosClient("http://qos")
    monkeypatch.setattr(client, "_json", lambda *args: {"id": "d1"})
    demand = client.begin("task-1", "imagegen-worker")
    assert demand is not None
    assert demand.task_id == "task-1"


@pytest.mark.asyncio
async def test_async_hold_releases_demand(monkeypatch) -> None:
    client = QosClient("http://qos")
    calls = []

    def fake_begin(*args, **kwargs):
        calls.append("begin")
        return type("D", (), {"id": "d1", "task_id": "t1"})()

    def fake_release(demand):
        calls.append("release")

    monkeypatch.setattr(client, "begin", fake_begin)
    monkeypatch.setattr(client, "release", fake_release)
    async with client.ahold("t1", "speech-asr-worker") as demand:
        assert demand is not None
    assert calls == ["begin", "release"]


def test_wait_until_idle_times_out() -> None:
    class AlwaysActive:
        def active(self, qos_class="INTERACTIVE", scope=None) -> bool:
            return True

    client = QosClient("http://qos")
    client.active = AlwaysActive().active  # type: ignore[method-assign]
    assert client.wait_until_idle(0.01, poll_s=0.001) is False


def test_yield_gate_budget_blocks_repeated_yield() -> None:
    class AlwaysActive:
        def active(self, qos_class="INTERACTIVE", scope=None) -> bool:
            return True

    gate = YieldGate(
        _FakeActiveAlways(), "imagegen-worker", max_yield_s=0.01,
        budget_s=0.001, window_s=10, cooldown_s=10, poll_s=0.001)
    assert gate.checkpoint(progress=1) is True
    assert gate.checkpoint(progress=2) is False
    assert gate.yielding is False


class _FakeActiveAlways:
    def active(self, qos_class="INTERACTIVE", scope=None) -> bool:
        return True
