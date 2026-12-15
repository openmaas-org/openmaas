# AI-MaaS - AI Model as a Service Platform
# Copyright (c) 2026 清如许 <solomonxu@163.com>
# SPDX-License-Identifier: Apache-2.0

"""Worker residency / GPU metrics (Phase 0, metrics only).

This module intentionally does not perform idle unloading. It only exposes
observable state so deployment policies can be evaluated before enabling any
automatic release.
"""

from __future__ import annotations

import time
from typing import Any

from prometheus_client import Counter, Gauge, Histogram

_STATES = {"COLD": 0, "LOADING": 1, "LOADED": 2, "UNLOADING": 3}
_REGISTRY: dict[str, Any] = {}


def _get(name: str, factory: Any) -> Any:
    if name not in _REGISTRY:
        _REGISTRY[name] = factory()
    return _REGISTRY[name]


def _gauge(name: str, doc: str, labels: list[str]) -> Gauge:
    return _get(name, lambda: Gauge(name, doc, labels))


def _counter(name: str, doc: str, labels: list[str]) -> Counter:
    return _get(name, lambda: Counter(name, doc, labels))


def _histogram(name: str, doc: str, labels: list[str]) -> Histogram:
    return _get(name, lambda: Histogram(name, doc, labels))


class WorkerMetrics:
    """Per-worker metric facade with bounded labels."""

    def __init__(self, worker_id: str, runtime_type: str) -> None:
        self.worker_id = worker_id or "unknown"
        self.runtime_type = runtime_type or "unknown"
        self._model_labels: tuple[str, str] | None = None
        self._state_name = "COLD"
        self._state = _gauge(
            "maas_worker_model_state",
            "Worker model residency state: 0=cold,1=loading,2=loaded,3=unloading",
            ["worker_id", "runtime_type", "model_id", "model_digest"],
        )
        self._state_info = _gauge(
            "maas_worker_model_state_info",
            "Worker model residency state info",
            ["worker_id", "runtime_type", "model_id", "model_digest", "state"],
        )
        self._inflight = _gauge(
            "maas_worker_inflight_requests",
            "Actual in-flight inference requests or image tasks",
            ["worker_id", "runtime_type"],
        )
        self._idle = _gauge(
            "maas_worker_idle_seconds",
            "Seconds since last worker activity",
            ["worker_id", "runtime_type", "model_id"],
        )
        self._last_active = _gauge(
            "maas_worker_last_active_timestamp_seconds",
            "Epoch seconds of last worker activity",
            ["worker_id", "runtime_type", "model_id"],
        )
        self._allocated = _gauge(
            "maas_worker_gpu_allocated_bytes",
            "GPU memory allocated in the reported process",
            ["worker_id", "runtime_type", "source"],
        )
        self._reserved = _gauge(
            "maas_worker_gpu_reserved_bytes",
            "GPU memory reserved in the reported process",
            ["worker_id", "runtime_type", "source"],
        )
        self._load_seconds = _histogram(
            "maas_worker_model_load_seconds",
            "Model load duration",
            ["worker_id", "runtime_type", "model_family"],
        )
        self._unload_seconds = _histogram(
            "maas_worker_model_unload_seconds",
            "Model unload duration",
            ["worker_id", "runtime_type", "model_family"],
        )
        self._load_total = _counter(
            "maas_worker_model_load_total",
            "Model load attempts",
            ["worker_id", "runtime_type", "result"],
        )
        self._unload_total = _counter(
            "maas_worker_model_unload_total",
            "Model unload attempts",
            ["worker_id", "runtime_type", "result"],
        )
        self.set_inflight(0)
        self.set_state("COLD")

    def set_state(self, state: str, model_id: str = "", model_digest: str = "",
                  model_family: str = "") -> None:
        """Set residency state and update info series without stale state=1."""
        name = state.upper()
        if name not in _STATES:
            name = "COLD"
        labels = (model_id or "", model_digest or "")
        if self._model_labels and self._model_labels != labels:
            old_id, old_digest = self._model_labels
            self._state.labels(self.worker_id, self.runtime_type, old_id, old_digest).set(0)
            self._state_info.labels(self.worker_id, self.runtime_type, old_id,
                                    old_digest, self._state_name).set(0)
            try:
                self._idle.remove(self.worker_id, self.runtime_type, old_id)
                self._last_active.remove(self.worker_id, self.runtime_type, old_id)
            except KeyError:
                pass
        self._model_labels = labels
        self._state_name = name
        self._state.labels(self.worker_id, self.runtime_type, *labels).set(_STATES[name])
        self._state_info.labels(self.worker_id, self.runtime_type, *labels, name).set(1)
        self._idle.labels(self.worker_id, self.runtime_type, labels[0]).set(0)

    def set_inflight(self, count: int) -> None:
        self._inflight.labels(self.worker_id, self.runtime_type).set(max(0, int(count)))

    def touch(self, model_id: str | None = None) -> None:
        now = time.time()
        mid = model_id if model_id is not None else (self._model_labels[0] if self._model_labels else "")
        self._last_active.labels(self.worker_id, self.runtime_type, mid).set(now)

    def set_idle(self, seconds: float, model_id: str | None = None) -> None:
        mid = model_id if model_id is not None else (self._model_labels[0] if self._model_labels else "")
        self._idle.labels(self.worker_id, self.runtime_type, mid).set(max(0.0, float(seconds)))

    def set_memory(self, allocated: int | None, reserved: int | None,
                   source: str = "worker_parent") -> None:
        if allocated is not None:
            self._allocated.labels(self.worker_id, self.runtime_type, source).set(max(0, int(allocated)))
        if reserved is not None:
            self._reserved.labels(self.worker_id, self.runtime_type, source).set(max(0, int(reserved)))

    def observe_load(self, seconds: float, model_family: str = "unknown",
                     result: str = "ok") -> None:
        self._load_seconds.labels(self.worker_id, self.runtime_type, model_family or "unknown").observe(
            max(0.0, float(seconds)))
        self._load_total.labels(self.worker_id, self.runtime_type, result).inc()

    def observe_unload(self, seconds: float, model_family: str = "unknown",
                       result: str = "ok") -> None:
        self._unload_seconds.labels(self.worker_id, self.runtime_type, model_family or "unknown").observe(
            max(0.0, float(seconds)))
        self._unload_total.labels(self.worker_id, self.runtime_type, result).inc()
