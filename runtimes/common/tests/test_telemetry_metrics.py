# AI-MaaS - AI Model as a Service Platform
# Copyright (c) 2026 清如许 <solomonxu@163.com>
# SPDX-License-Identifier: Apache-2.0

"""遥测/指标快照单测。"""

from __future__ import annotations

from maas_runtime import model_cache_metrics
from maas_runtime.gpu_telemetry import GpuTelemetryClient


def test_telemetry_posts_event_and_stats() -> None:
    class _Client(GpuTelemetryClient):
        def __init__(self) -> None:
            super().__init__("http://governor", 0, "node-1", "worker-1")
            self.calls: list[tuple[str, dict]] = []

        def _post(self, path: str, payload: dict, tenant_id=None) -> bool:
            self.calls.append((path, payload, tenant_id))
            return True

    client = _Client()
    assert client.record_event("guard_unload", "unmanaged", {"model": "x"})
    assert client.report_stats({"cache_hits": 3, "cache_misses": 2,
                                "cache_evictions": 1, "idle_unloads": 4,
                                "guard_unloads": 5, "resident_endpoints": 1})
    assert client.calls[0][0] == "/internal/gpu/events"
    assert client.calls[0][1]["type"] == "guard_unload"
    assert client.calls[0][2] is None
    assert client.calls[1][0] == "/internal/gpu/worker-stats"
    assert client.calls[1][1]["cacheHits"] == 3
    assert client.record_event("idle_unload", "idle_ttl", tenant_id=7)
    assert client.calls[2][2] == 7
    assert client.record_event("resident_loaded", "model_loaded", {"modelId": "m"},
                                lease_id="42", phase="resident_loaded")
    assert client.calls[3][1]["leaseId"] == "42"
    assert client.calls[3][1]["phase"] == "resident_loaded"


def test_cache_metrics_snapshot_has_counter_keys() -> None:
    snap = model_cache_metrics.snapshot()
    assert set(snap) == {"hits", "misses", "evictions", "entries", "bytes"}
    assert snap["hits"] >= 0


def test_cache_gc_emits_eviction_only_when_entries_removed() -> None:
    from pathlib import Path
    from maas_runtime.model_cache_gc import ModelCacheGC

    class _Cache:
        root = Path("/tmp/non-existent-maas-cache")

    calls: list[tuple] = []
    gc = ModelCacheGC(_Cache(), max_bytes=1, high_watermark=85, low_watermark=75,
                      on_evict=lambda reason, entries, reclaimed: calls.append(
                          (reason, entries, reclaimed)))
    gc._notify_evict(0, 0, "pressure")
    gc._notify_evict(2, 1024, "ttl")
    assert calls == [("ttl", 2, 1024)]
