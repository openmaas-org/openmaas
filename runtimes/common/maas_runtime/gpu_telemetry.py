# AI-MaaS - AI Model as a Service Platform
# Copyright (c) 2026 清如许 <solomonxu@163.com>
# SPDX-License-Identifier: Apache-2.0

"""GPU 运行时遥测客户端：事件上报与 worker 计数快照。

与 GPU Lease 分离，失败只记录日志，不影响推理主链路。
"""

from __future__ import annotations

import json
import logging
import urllib.request

logger = logging.getLogger(__name__)


class GpuTelemetryClient:
    """向 scheduler 上报 GPU runtime 事件/worker 快照。"""

    def __init__(self, base_url: str, tenant_id: int, node_id: str,
                 worker_id: str = "", internal_token: str = "") -> None:
        self._base = str(base_url or "").rstrip("/")
        self._tenant_id = int(tenant_id)
        self._node_id = str(node_id or "")
        self._worker_id = str(worker_id or node_id or "worker")
        self._internal_token = internal_token or ""

    def record_event(self, event_type: str, reason: str,
                     detail: dict | None = None, device_index: int | None = None,
                     tenant_id: int | None = None, lease_id: str | None = None,
                     correlation_id: str | None = None, task_id: str | None = None,
                     phase: str | None = None) -> bool:
        """写一条 gpu_event；传入 leaseId 时同时挂到租约时间线。"""
        payload = {
            "type": event_type,
            "nodeId": self._node_id,
            "deviceIndex": device_index,
            "actor": "system",
            "reason": reason,
            "detail": detail or {},
        }
        if lease_id:
            payload["leaseId"] = lease_id
        if correlation_id:
            payload["correlationId"] = correlation_id
        if task_id:
            payload["taskId"] = task_id
        if phase:
            payload["phase"] = phase
        return self._post("/internal/gpu/events", payload, tenant_id=tenant_id)

    def report_stats(self, stats: dict, tenant_id: int | None = None) -> bool:
        """上报 worker 累计计数快照；失败返回 False。"""
        payload = {
            "nodeId": self._node_id,
            "workerId": self._worker_id,
            "residentEndpoints": int(stats.get("resident_endpoints", 0)),
            "cacheHits": int(stats.get("cache_hits", 0)),
            "cacheMisses": int(stats.get("cache_misses", 0)),
            "cacheEvictions": int(stats.get("cache_evictions", 0)),
            "idleUnloads": int(stats.get("idle_unloads", 0)),
            "guardUnloads": int(stats.get("guard_unloads", 0)),
        }
        return self._post("/internal/gpu/worker-stats", payload, tenant_id=tenant_id)

    def _post(self, path: str, payload: dict, tenant_id: int | None = None) -> bool:
        if not self._base:
            return False
        try:
            req = urllib.request.Request(
                self._base + path,
                data=json.dumps(payload, ensure_ascii=False).encode("utf-8"),
                headers=self._headers(tenant_id), method="POST")
            with urllib.request.urlopen(req, timeout=10) as resp:
                root = json.loads(resp.read().decode("utf-8") or "{}")
                if int(root.get("code", 0)) != 0:
                    logger.warning("[GPU TELEMETRY] %s rejected code=%s message=%s",
                                   path, root.get("code"), root.get("message"))
                    return False
                return True
        except Exception as exc:  # noqa: BLE001 - 遥测失败不影响主流程
            logger.warning("[GPU TELEMETRY] %s failed: %s", path, exc)
            return False

    def _headers(self, tenant_id: int | None = None) -> dict[str, str]:
        effective = self._tenant_id if tenant_id is None else int(tenant_id)
        headers = {
            "Content-Type": "application/json",
            "X-Tenant-Id": str(effective),
        }
        if self._internal_token:
            headers["X-Internal-Token"] = self._internal_token
        return headers
