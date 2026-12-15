# AI-MaaS - AI Model as a Service Platform
# Copyright (c) 2026 清如许 <solomonxu@163.com>
# SPDX-License-Identifier: Apache-2.0

"""共享模型缓存 Prometheus 指标（可选依赖）。"""

from __future__ import annotations

try:
    from prometheus_client import Counter, Gauge  # noqa: PLC0415
except Exception:  # noqa: BLE001
    Counter = Gauge = None  # type: ignore[assignment]

if Gauge is not None:
    CACHE_BYTES = Gauge("maas_model_cache_bytes", "Shared model cache bytes")
    CACHE_ENTRIES = Gauge("maas_model_cache_entries", "Shared model cache entries")
    CACHE_HITS = Counter("maas_model_cache_hits_total", "Model cache hit count")
    CACHE_MISSES = Counter("maas_model_cache_misses_total", "Model cache miss count")
    CACHE_EVICTED = Counter("maas_model_cache_evicted_total", "Model cache eviction count")
else:
    CACHE_BYTES = CACHE_ENTRIES = CACHE_HITS = CACHE_MISSES = CACHE_EVICTED = None  # type: ignore[assignment]


def set_usage(entries: int, size_bytes: int) -> None:
    """更新缓存条目与占用字节。"""
    if CACHE_ENTRIES is not None:
        CACHE_ENTRIES.set(entries)
        CACHE_BYTES.set(size_bytes)


def hit() -> None:
    if CACHE_HITS is not None:
        CACHE_HITS.inc()


def miss() -> None:
    if CACHE_MISSES is not None:
        CACHE_MISSES.inc()


def evicted(count: int = 1) -> None:
    if CACHE_EVICTED is not None and count > 0:
        CACHE_EVICTED.inc(count)


def snapshot() -> dict[str, int]:
    """读取缓存累计计数与当前占用，供 worker 快照上报。"""
    if CACHE_HITS is None:
        return {"hits": 0, "misses": 0, "evictions": 0, "entries": 0, "bytes": 0}
    return {
        "hits": int(CACHE_HITS._value.get()),
        "misses": int(CACHE_MISSES._value.get()),
        "evictions": int(CACHE_EVICTED._value.get()),
        "entries": int(CACHE_ENTRIES._value.get()),
        "bytes": int(CACHE_BYTES._value.get()),
    }
