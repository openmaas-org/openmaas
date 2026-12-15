"""GPU 租约客户端超时、重试与对账测试。"""

from __future__ import annotations

import json
import urllib.request

import pytest

from maas_runtime.gpu_lease import GpuLease, GpuLeaseClient, GpuLeaseError


def test_timeout_is_normalized(monkeypatch: pytest.MonkeyPatch) -> None:
    client = GpuLeaseClient("http://governor", 0, "worker", http_timeout_s=7)

    def timeout(*_args, **_kwargs):
        raise TimeoutError("timed out")

    monkeypatch.setattr(urllib.request, "urlopen", timeout)

    with pytest.raises(GpuLeaseError) as caught:
        client.preflight(1024, "test-worker")
    assert caught.value.code == "GPU_LEASE_GOVERNOR_TIMEOUT"
    assert caught.value.retryable is True
    assert "7s" in str(caught.value)


def test_acquire_retries_timeout(monkeypatch: pytest.MonkeyPatch) -> None:
    client = GpuLeaseClient("http://governor", 0, "worker")
    calls = {"n": 0}

    def fake_json(method, path, body, fencing_token=None):
        calls["n"] += 1
        if calls["n"] == 1:
            raise GpuLeaseError("timeout", code="GPU_LEASE_GOVERNOR_TIMEOUT", retryable=True)
        return {"id": "lease-1", "fencingToken": "token", "state": "RESERVED"}

    monkeypatch.setattr(client, "_json", fake_json)
    monkeypatch.setattr("maas_runtime.gpu_lease.time.sleep", lambda _seconds: None)

    lease = client.acquire("task-1", 1024, "test-worker")
    assert lease == GpuLease("lease-1", "token")
    assert calls["n"] == 2


def test_acquire_reconciles_late_lease(monkeypatch: pytest.MonkeyPatch) -> None:
    client = GpuLeaseClient("http://governor", 0, "worker")

    def fake_retry(method, path, body, fencing_token=None):
        if path == "/internal/gpu/leases":
            raise GpuLeaseError("timeout", code="GPU_LEASE_GOVERNOR_TIMEOUT", retryable=True)
        if path.startswith("/internal/gpu/leases/by-task"):
            return {"id": "late-lease", "fencingToken": "late-token", "state": "RESERVED"}
        raise AssertionError(path)

    monkeypatch.setattr(client, "_json_retry", fake_retry)
    monkeypatch.setattr("maas_runtime.gpu_lease.time.sleep", lambda _seconds: None)

    lease = client.acquire("task-late", 1024, "test-worker")
    assert lease == GpuLease("late-lease", "late-token")


def test_release_retries_timeout(monkeypatch: pytest.MonkeyPatch) -> None:
    client = GpuLeaseClient("http://governor", 0, "worker")
    calls = {"n": 0}

    def fake_json(method, path, body, fencing_token=None):
        calls["n"] += 1
        if calls["n"] == 1:
            raise GpuLeaseError("timeout", code="GPU_LEASE_GOVERNOR_TIMEOUT", retryable=True)
        return {}

    monkeypatch.setattr(client, "_json", fake_json)
    monkeypatch.setattr("maas_runtime.gpu_lease.time.sleep", lambda _seconds: None)

    client.release(GpuLease("lease-1", "token"), "test")
    assert calls["n"] == 2


def test_acquire_sends_exclusive_flag(monkeypatch: pytest.MonkeyPatch) -> None:
    client = GpuLeaseClient("http://governor", 0, "worker")
    captured: dict = {}

    def fake_json(method, path, body, fencing_token=None):
        captured["body"] = json.loads(body)
        return {"id": "lease-1", "fencingToken": "token", "state": "RESERVED"}

    monkeypatch.setattr(client, "_json", fake_json)

    client.acquire("compress:1", 8192, "model-compressor", exclusive=True)

    assert captured["body"]["exclusive"] is True
