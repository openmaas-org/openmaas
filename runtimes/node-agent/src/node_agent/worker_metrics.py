# AI-MaaS - AI Model as a Service Platform
# Copyright (c) 2026 清如许 <solomonxu@163.com>
# SPDX-License-Identifier: Apache-2.0

"""Collect worker and node metrics for Phase 0 heartbeat aggregation.

The node-agent is local to the worker containers. It scrapes the worker
health port (8001) and forwards a bounded set of samples through the existing
heartbeat; Prometheus only needs to reach node-service.
"""

from __future__ import annotations

import re
import urllib.request
from typing import Any

WORKER_ROLES = {"model-inference-worker", "imagegen-worker"}
METRICS_PORT = 8001
MAX_SAMPLES = 200
_SAMPLE = re.compile(
    r"^([a-zA-Z_:][a-zA-Z0-9_:]*)(?:\{(.*)\})?\s+([-+]?[0-9]*\.?[0-9]+(?:[eE][-+]?[0-9]+)?)$")
_LABEL = re.compile(r'([a-zA-Z_][a-zA-Z0-9_]*)="((?:\\.|[^"\\])*)"')


def collect_metrics(docker: Any, specs: dict[str, dict[str, Any]],
                    env: dict[str, Any]) -> list[dict[str, Any]]:
    """Collect node GPU/GTT and local worker samples."""
    samples: list[dict[str, Any]] = []
    _gpu_samples(samples, env)
    try:
        for container in docker.list_managed():
            if container.status != "running":
                continue
            labels = container.labels or {}
            component_id = labels.get("maas.component_id", "")
            role = labels.get("maas.role") or specs.get(component_id, {}).get("role", "")
            if role not in WORKER_ROLES:
                continue
            ip = _container_ip(container)
            if not ip:
                continue
            text = _fetch(f"http://{ip}:{METRICS_PORT}/metrics")
            if not text:
                continue
            samples.extend(_parse(text))
            if len(samples) >= MAX_SAMPLES:
                break
    except Exception:  # noqa: BLE001 - metrics must never break heartbeat
        pass
    return samples[:MAX_SAMPLES]


def _gpu_samples(out: list[dict[str, Any]], env: dict[str, Any]) -> None:
    for gpu in env.get("gpus") or []:
        labels = {"index": str(gpu.get("index", 0)), "vendor": str(gpu.get("vendor", "unknown"))}
        _add(out, "maas_node_gpu_memory_total_bytes", labels, gpu.get("memoryTotalBytes"))
        _add(out, "maas_node_gpu_memory_used_bytes", labels, gpu.get("memoryUsedBytes"))
        total = gpu.get("memoryTotalBytes")
        used = gpu.get("memoryUsedBytes")
        if isinstance(total, (int, float)) and isinstance(used, (int, float)):
            _add(out, "maas_node_gpu_memory_free_bytes", labels, max(0, total - used))
    _add(out, "maas_node_gtt_total_bytes", {}, env.get("gttTotalBytes"))
    _add(out, "maas_node_gtt_used_bytes", {}, env.get("gttUsedBytes"))


def _add(out: list[dict[str, Any]], name: str, labels: dict[str, str],
         value: Any) -> None:
    if isinstance(value, bool) or not isinstance(value, (int, float)):
        return
    out.append({"name": name, "labels": labels, "value": float(value)})


def _container_ip(container: Any) -> str | None:
    networks = (container.attrs.get("NetworkSettings") or {}).get("Networks") or {}
    for network in networks.values():
        ip = network.get("IPAddress")
        if ip:
            return ip
    return None


def _fetch(url: str) -> str | None:
    try:
        with urllib.request.urlopen(url, timeout=2) as response:
            if response.status != 200:
                return None
            return response.read(256 * 1024).decode("utf-8", errors="replace")
    except Exception:  # noqa: BLE001 - unreachable worker is normal during startup
        return None


def _parse(text: str) -> list[dict[str, Any]]:
    out: list[dict[str, Any]] = []
    for line in text.splitlines():
        if not line.startswith("maas_worker_"):
            continue
        match = _SAMPLE.match(line.strip())
        if not match:
            continue
        name, raw_labels, raw_value = match.groups()
        try:
            value = float(raw_value)
        except ValueError:
            continue
        labels = {k: _unescape(v) for k, v in _LABEL.findall(raw_labels or "")}
        out.append({"name": name, "labels": labels, "value": value})
    return out


def _unescape(value: str) -> str:
    return (value.replace("\\\\", "\\").replace('\\"', '"')
            .replace("\\n", "\n"))
