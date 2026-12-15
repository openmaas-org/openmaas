"""GPU QoS demand HTTP 客户端；失败 fail-open，不阻塞业务。"""

from __future__ import annotations

import asyncio
import json
import logging
import threading
import time
import urllib.error
import urllib.parse
import urllib.request
from contextlib import asynccontextmanager, contextmanager
from dataclasses import dataclass
from typing import Iterator

from maas_runtime.qos import metrics

logger = logging.getLogger(__name__)


@dataclass(frozen=True)
class QosScope:
    """demand 作用域；空字段表示不按该维度过滤。"""

    node_id: str | None = None
    device_index: int | None = None
    pool: str | None = None

    def as_params(self) -> dict[str, str]:
        """转换为查询参数。"""
        params: dict[str, str] = {}
        if self.node_id:
            params["nodeId"] = self.node_id
        if self.device_index is not None:
            params["deviceIndex"] = str(self.device_index)
        if self.pool:
            params["pool"] = self.pool
        return params


@dataclass(frozen=True)
class QosDemand:
    """一次已注册的 demand。"""

    id: str
    task_id: str
    qos_class: str = "INTERACTIVE"


class QosClient:
    """GPU QoS demand 客户端；所有失败都 fail-open。"""

    def __init__(self, base_url: str, tenant_id: int = 0,
                 worker_id: str = "", internal_token: str = "",
                 enabled: bool = True, ttl_seconds: int = 90,
                 heartbeat_seconds: int = 15) -> None:
        self._base = str(base_url or "").rstrip("/")
        self._tenant_id = int(tenant_id)
        self._worker_id = str(worker_id or "worker")
        self._token = internal_token or ""
        self._enabled = bool(enabled and self._base)
        self._ttl = max(10, min(600, int(ttl_seconds)))
        self._heartbeat = max(5, int(heartbeat_seconds))
        self._active_cache: dict[tuple[str, str], tuple[float, bool]] = {}

    def begin(self, task_id: str, runtime_type: str,
              qos_class: str = "INTERACTIVE", *,
              scope: QosScope | None = None, priority: int = 50,
              deadline_ms: int | None = None,
              reason: str = "user-request",
              ttl_seconds: int | None = None) -> QosDemand | None:
        """注册 demand；失败返回 None。"""
        if not self._enabled:
            return None
        ttl = self._ttl if ttl_seconds is None else int(ttl_seconds)
        scope = scope or QosScope()
        body = {
            "taskId": task_id,
            "runtimeType": runtime_type,
            "qosClass": str(qos_class or "INTERACTIVE").upper(),
            "workerId": self._worker_id,
            "nodeId": scope.node_id,
            "deviceIndex": scope.device_index,
            "pool": scope.pool,
            "priority": max(0, min(100, int(priority))),
            "deadlineMs": deadline_ms,
            "reason": reason,
            "ttlSeconds": max(10, min(600, ttl)),
        }
        try:
            data = self._json("POST", "/internal/gpu/qos/demands", body)
            return QosDemand(str(data["id"]), task_id,
                             str(data.get("qosClass") or qos_class).upper())
        except Exception as exc:  # noqa: BLE001 - fail-open
            logger.warning("[GPU QOS] begin failed taskId=%s err=%s", task_id, exc)
            return None

    def heartbeat(self, demand: QosDemand | None) -> None:
        """续期；不延长 deadline。"""
        if demand is None:
            return
        try:
            self._json("POST", f"/internal/gpu/qos/demands/{demand.id}/heartbeat"
                       f"?ttlSeconds={self._ttl}", None)
        except Exception as exc:  # noqa: BLE001 - fail-open
            logger.warning("[GPU QOS] heartbeat failed id=%s err=%s", demand.id, exc)

    def release(self, demand: QosDemand | None) -> None:
        """释放；失败由 TTL 兜底。"""
        if demand is None:
            return
        try:
            self._json("DELETE", f"/internal/gpu/qos/demands/{demand.id}", None)
        except Exception as exc:  # noqa: BLE001 - fail-open
            logger.warning("[GPU QOS] release failed id=%s err=%s", demand.id, exc)

    def active(self, qos_class: str = "INTERACTIVE",
               scope: QosScope | None = None) -> bool:
        """查询当前是否有目标 demand；短缓存避免高频 HTTP。"""
        if not self._enabled:
            return False
        params = dict(scope.as_params() if scope else {})
        params["qosClass"] = str(qos_class or "INTERACTIVE").upper()
        key = (params["qosClass"], urllib.parse.urlencode(sorted(params.items())))
        now = time.monotonic()
        cached = self._active_cache.get(key)
        if cached and now - cached[0] < 1.0:
            return cached[1]
        try:
            data = self._json("GET", "/internal/gpu/qos/demands?"
                              + urllib.parse.urlencode(params), None)
            value = bool(data.get("active"))
            metrics.observe_state(params["qosClass"], value,
                                  int(data.get("oldestAgeMs") or 0))
        except Exception:  # noqa: BLE001 - 查询失败不阻断批处理
            value = False
        self._active_cache[key] = (now, value)
        return value

    def state(self, qos_class: str = "", scope: QosScope | None = None) -> dict:
        """查询原始 demand 摘要；失败返回空对象。"""
        if not self._enabled:
            return {}
        params = dict(scope.as_params() if scope else {})
        if qos_class:
            params["qosClass"] = str(qos_class).upper()
        try:
            return self._json("GET", "/internal/gpu/qos/demands?"
                              + urllib.parse.urlencode(params), None)
        except Exception as exc:  # noqa: BLE001 - 只读查询 fail-open
            logger.warning("[GPU QOS] state failed err=%s", exc)
            return {}

    @contextmanager
    def hold(self, task_id: str, runtime_type: str,
             qos_class: str = "INTERACTIVE", *,
             scope: QosScope | None = None, priority: int = 50,
             deadline_ms: int | None = None,
             reason: str = "user-request") -> Iterator[QosDemand | None]:
        """请求期间持有 demand；心跳线程避免长请求过期。"""
        demand = self.begin(
            task_id, runtime_type, qos_class, scope=scope, priority=priority,
            deadline_ms=deadline_ms, reason=reason)
        stop = threading.Event()

        def beat() -> None:
            while not stop.wait(self._heartbeat):
                self.heartbeat(demand)

        thread = None
        if demand is not None:
            thread = threading.Thread(target=beat, daemon=True,
                                      name="gpu-qos-heartbeat")
            thread.start()
        try:
            yield demand
        finally:
            stop.set()
            if thread is not None:
                thread.join(timeout=1)
            self.release(demand)

    def wait_until_idle(self, timeout_s: float = 0.0,
                        poll_s: float = 1.0,
                        scope: QosScope | None = None,
                        runtime_type: str = "unknown") -> bool:
        """批次准入：等待交互 demand 清空；超时返回 False。"""
        if not self._enabled:
            return True
        deadline = time.monotonic() + max(0.0, float(timeout_s))
        while self.active(scope=scope):
            if timeout_s <= 0 or time.monotonic() >= deadline:
                metrics.observe_admission_timeout(runtime_type)
                return False
            time.sleep(max(0.05, min(float(poll_s), 5.0)))
        return True

    @asynccontextmanager
    async def ahold(self, task_id: str, runtime_type: str,
                    qos_class: str = "INTERACTIVE", *,
                    scope: QosScope | None = None, priority: int = 50,
                    deadline_ms: int | None = None,
                    reason: str = "user-request"):
        """异步上下文：HTTP 注册/心跳/释放放到线程，避免阻塞事件循环。"""
        demand = await asyncio.to_thread(
            self.begin, task_id, runtime_type, qos_class,
            scope=scope, priority=priority, deadline_ms=deadline_ms, reason=reason)
        stop = asyncio.Event()

        async def beat() -> None:
            while not stop.is_set():
                try:
                    await asyncio.wait_for(stop.wait(), timeout=self._heartbeat)
                except asyncio.TimeoutError:
                    await asyncio.to_thread(self.heartbeat, demand)

        task = asyncio.create_task(beat()) if demand is not None else None
        try:
            yield demand
        finally:
            stop.set()
            if task is not None:
                try:
                    await task
                except asyncio.CancelledError:
                    pass
            await asyncio.to_thread(self.release, demand)

    def hold_interactive(self, task_id: str, runtime_type: str):
        """兼容旧调用：持有 INTERACTIVE demand。"""
        return self.hold(task_id, runtime_type, "INTERACTIVE")

    def _json(self, method: str, path: str, body: dict | None) -> dict:
        headers = {"X-Tenant-Id": str(self._tenant_id)}
        if self._token:
            headers["X-Internal-Token"] = self._token
        data = None
        if body is not None:
            headers["Content-Type"] = "application/json"
            data = json.dumps(body).encode("utf-8")
        req = urllib.request.Request(self._base + path, data=data,
                                     headers=headers, method=method)
        try:
            with urllib.request.urlopen(req, timeout=5) as resp:
                root = json.loads(resp.read().decode("utf-8") or "{}")
        except urllib.error.HTTPError as exc:
            detail = exc.read().decode("utf-8", "ignore")
            raise RuntimeError(f"GPU QoS HTTP {exc.code}: {detail}") from exc
        if root.get("code", 0) != 0:
            raise RuntimeError(str(root.get("message", "GPU QoS error")))
        return root.get("data") if isinstance(root.get("data"), dict) else {}
