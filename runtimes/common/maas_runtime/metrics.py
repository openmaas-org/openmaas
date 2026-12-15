# AI-MaaS - AI Model as a Service Platform
# Copyright (c) 2026 清如许 <solomonxu@163.com>
# SPDX-License-Identifier: Apache-2.0

"""Prometheus 指标封装（延迟导入）。"""

from __future__ import annotations

from typing import Any

_REGISTRY: dict[str, Any] = {}


def task_counter() -> Any:
    return _get_or_create(
        "maas_runtime_tasks_total",
        "Runtime tasks processed",
        ["runtime_type", "status"],
    )


def task_duration_histogram() -> Any:
    return _get_or_create(
        "maas_runtime_task_duration_seconds",
        "Runtime task duration",
        ["runtime_type"],
    )


def _get_or_create(name: str, documentation: str, labels: list[str]) -> Any:
    if name in _REGISTRY:
        return _REGISTRY[name]
    from prometheus_client import Counter, Histogram  # 延迟导入

    metric_cls = Counter if name.endswith("_total") else Histogram
    metric = metric_cls(name, documentation, labels)
    _REGISTRY[name] = metric
    return metric
