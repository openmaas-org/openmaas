# AI-MaaS - AI Model as a Service Platform
# Copyright (c) 2026 清如许 <solomonxu@163.com>
# SPDX-License-Identifier: Apache-2.0

"""Ollama worker 空闲/guard 指标（可选依赖）。"""

from __future__ import annotations

try:
    from prometheus_client import Counter, Gauge  # noqa: PLC0415
except Exception:  # noqa: BLE001
    Counter = Gauge = None  # type: ignore[assignment]

if Gauge is not None:
    IDLE_SECONDS = Gauge(
        "maas_ollama_endpoint_idle_seconds",
        "Ollama endpoint idle seconds",
        ["node_id", "endpoint_id"],
    )
    IDLE_UNLOAD = Counter(
        "maas_ollama_idle_unload_total",
        "Ollama idle unload count",
        ["node_id", "result"],
    )
    GUARD_UNLOAD = Counter(
        "maas_ollama_guard_unload_total",
        "Ollama guard unload count",
        ["node_id", "reason"],
    )
    ACTIVATION = Counter(
        "maas_ollama_activation_total",
        "Ollama endpoint activation count",
        ["node_id"],
    )
else:
    IDLE_SECONDS = IDLE_UNLOAD = GUARD_UNLOAD = ACTIVATION = None  # type: ignore[assignment]


def set_idle(node_id: str, endpoint_id: str, seconds: float) -> None:
    if IDLE_SECONDS is not None:
        IDLE_SECONDS.labels(node_id, endpoint_id).set(max(0.0, float(seconds)))


def clear_idle(node_id: str, endpoint_id: str) -> None:
    if IDLE_SECONDS is not None:
        try:
            IDLE_SECONDS.remove(node_id, endpoint_id)
        except KeyError:
            pass


def inc_idle_unload(node_id: str, result: str = "ok") -> None:
    if IDLE_UNLOAD is not None:
        IDLE_UNLOAD.labels(node_id, result).inc()


def inc_guard_unload(node_id: str, reason: str = "unmanaged") -> None:
    if GUARD_UNLOAD is not None:
        GUARD_UNLOAD.labels(node_id, reason).inc()


def inc_activation(node_id: str) -> None:
    if ACTIVATION is not None:
        ACTIVATION.labels(node_id).inc()


def snapshot() -> dict[str, int]:
    """读取累计卸载/激活计数，供 worker 快照上报。"""
    return {
        "idle_unloads": _counter_total(IDLE_UNLOAD),
        "guard_unloads": _counter_total(GUARD_UNLOAD),
        "activations": _counter_total(ACTIVATION),
    }


def _counter_total(counter: object) -> int:
    """汇总带标签 Counter 的当前值。"""
    if counter is None:
        return 0
    try:
        total = 0.0
        for metric in counter.collect():  # type: ignore[attr-defined]
            for sample in metric.samples:
                if sample.name.endswith("_total"):
                    total += float(sample.value)
        return int(total)
    except Exception:  # noqa: BLE001 - 指标读取失败不影响服务
        return 0
