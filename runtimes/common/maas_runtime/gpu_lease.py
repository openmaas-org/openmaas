# AI-MaaS - AI Model as a Service Platform
# Copyright (c) 2026 清如许 <solomonxu@163.com>
# SPDX-License-Identifier: Apache-2.0

"""GPU Governor 共享客户端。

GPU Lease 表示显存预算准入；与 model_cache 的 [MODEL CACHE LEASE]
（模型文件缓存租约）不是同一类资源。
"""

from __future__ import annotations

import json
import logging
import os
import time
import urllib.error
import urllib.parse
import urllib.request
from dataclasses import dataclass

logger = logging.getLogger(__name__)


class GpuLeaseError(RuntimeError):
    """GPU 准入租约申请/等待失败。"""

    def __init__(self, message: str, code: str = "GPU_LEASE_ERROR",
                 retryable: bool = False) -> None:
        super().__init__(message)
        self.code = code
        self.retryable = retryable


@dataclass(frozen=True)
class GpuLease:
    """已获取的 GPU 显存预算租约。"""

    id: str
    fencing_token: str


class GpuLeaseClient:
    """通过 GPU Governor 申请/释放显存预算租约。"""

    def __init__(self, base_url: str, tenant_id: int, worker_id: str,
                 internal_token: str = "", max_wait_ms: int = 300000,
                 poll_ms: int = 2000, enabled: bool = True,
                 node_id: str = "", http_timeout_s: float | None = None) -> None:
        self._enabled = bool(enabled)
        self._base = str(base_url or "").rstrip("/")
        self._tenant_id = int(tenant_id)
        self._worker_id = str(worker_id or "worker")
        self._node_id = str(node_id or "")
        self._internal_token = internal_token or ""
        self._max_wait_ms = max(0, int(max_wait_ms))
        self._poll_s = max(0.2, float(poll_ms) / 1000.0)
        configured = http_timeout_s if http_timeout_s is not None else os.environ.get(
            "GPU_LEASE_HTTP_TIMEOUT_S", "60")
        self._http_timeout_s = max(5.0, float(configured))

    def acquire(self, task_id: str, required_mb: int,
                runtime_type: str, priority: int = 50,
                ttl_seconds: int = 900,
                lease_type: str = "TASK",
                max_wait_ms: int | None = None,
                exclusive: bool = False) -> GpuLease | None:
        """申请租约；未启用时返回 None。"""
        if not self._enabled:
            return None
        wait_ms = self._max_wait_ms if max_wait_ms is None else max(0, int(max_wait_ms))
        payload = json.dumps({
            "taskId": task_id,
            "workerId": self._worker_id,
            "runtimeType": runtime_type,
            "requiredMb": int(required_mb),
            "priority": int(priority),
            "ttlSeconds": int(ttl_seconds),
            "maxWaitMs": wait_ms,
            "leaseType": lease_type,
            "nodeId": self._node_id or None,
            "exclusive": bool(exclusive),
        }).encode("utf-8")
        try:
            data = self._json_retry("POST", "/internal/gpu/leases", payload)
        except GpuLeaseError as exc:
            if exc.code != "GPU_LEASE_GOVERNOR_TIMEOUT":
                raise
            # 服务端可能已创建租约但响应超时；按 taskId 对账，避免孤儿租约。
            logger.warning("[GPU LEASE] acquire timeout taskId=%s; reconciling", task_id)
            time.sleep(1.0)
            data = self._find_by_task(task_id)
            if data is None:
                raise
        lease_id = str(data.get("id", ""))
        token = str(data.get("fencingToken", ""))
        if not lease_id or not token:
            raise GpuLeaseError("GPU lease response missing id/token")
        deadline = time.monotonic() + wait_ms / 1000.0
        while data.get("state") == "QUEUED":
            if time.monotonic() >= deadline:
                try:
                    self._release(lease_id, token, "queue timeout")
                except GpuLeaseError:
                    logger.warning("[GPU LEASE] queue-timeout release failed leaseId=%s",
                                   lease_id, exc_info=True)
                raise GpuLeaseError("GPU lease queue timeout",
                                    code="GPU_LEASE_QUEUE_TIMEOUT")
            time.sleep(self._poll_s)
            data = self._json_retry("GET", f"/internal/gpu/leases/{lease_id}", None)
        if data.get("state") != "RESERVED":
            raise GpuLeaseError(f"GPU lease state={data.get('state')}",
                                code="GPU_LEASE_INVALID_STATE")
        logger.info("[GPU LEASE] acquired leaseId=%s taskId=%s requiredMb=%s",
                    lease_id, task_id, required_mb)
        return GpuLease(lease_id, token)

    def preflight(self, required_mb: int, runtime_type: str) -> dict:
        """无副作用准入预检；不创建租约。"""
        return self._json("POST", "/internal/gpu/leases/preflight", json.dumps({
            "runtimeType": runtime_type,
            "requiredMb": int(required_mb),
            "nodeId": self._node_id or None,
        }).encode("utf-8"))

    def heartbeat(self, lease: GpuLease, ttl_seconds: int = 900) -> None:
        """续租。"""
        self._json("POST", f"/internal/gpu/leases/{lease.id}/heartbeat"
                   f"?ttlSeconds={int(ttl_seconds)}", None, lease.fencing_token)

    def report_task_context(self, context: dict) -> bool:
        """上报任务上下文/实际显存；失败只记录，不影响任务。"""
        if not self._base:
            return False
        try:
            self._json("POST", "/internal/gpu/task-context",
                       json.dumps(context, ensure_ascii=False).encode("utf-8"))
            return True
        except Exception as exc:  # noqa: BLE001 - 遥测失败不阻断任务
            logger.warning("[GPU TASK CONTEXT] report failed taskId=%s err=%s",
                           context.get("taskId"), exc)
            return False

    def release(self, lease: GpuLease | None, reason: str = "released",
                observed_released_mb: int | None = None) -> None:
        """释放租约；幂等重试，最终失败由 TTL reaper 兜底。"""
        if lease is None:
            return
        try:
            self._release(lease.id, lease.fencing_token, reason, observed_released_mb)
            logger.info("[GPU LEASE] released leaseId=%s reason=%s observedMb=%s",
                        lease.id, reason, observed_released_mb)
        except Exception as exc:  # noqa: BLE001 - 不覆盖任务结果
            logger.warning("[GPU LEASE] release failed leaseId=%s err=%s", lease.id, exc)

    def _release(self, lease_id: str, token: str, reason: str,
                 observed_released_mb: int | None = None) -> None:
        query = f"reason={urllib.parse.quote(reason)}"
        if observed_released_mb is not None:
            query += f"&observedReleasedMb={int(observed_released_mb)}"
        self._json_retry("DELETE", f"/internal/gpu/leases/{lease_id}?{query}", None, token)

    def _find_by_task(self, task_id: str) -> dict | None:
        """按 taskId 查询活跃租约；用于客户端超时后的幂等对账。"""
        query = urllib.parse.urlencode({"taskId": task_id})
        try:
            return self._json_retry("GET", f"/internal/gpu/leases/by-task?{query}", None)
        except GpuLeaseError as exc:
            if exc.code == "GPU_LEASE_GOVERNOR_HTTP" and "404" in str(exc):
                return None
            raise

    def _json_retry(self, method: str, path: str, body: bytes | None,
                    fencing_token: str | None = None) -> dict:
        """对幂等请求做有限重试；租约申请由服务端按 taskId 去重。"""
        last: GpuLeaseError | None = None
        for attempt in range(3):
            try:
                return self._json(method, path, body, fencing_token)
            except GpuLeaseError as exc:
                last = exc
                if not exc.retryable or attempt >= 2:
                    raise
                logger.warning("[GPU LEASE] %s %s retry attempt=%s code=%s err=%s",
                               method, path, attempt + 1, exc.code, exc)
                time.sleep(0.5 * (attempt + 1))
        raise last or GpuLeaseError("GPU governor request failed")

    def _json(self, method: str, path: str, body: bytes | None,
              fencing_token: str | None = None) -> dict:
        headers = self._headers(fencing_token)
        if body is not None:
            headers["Content-Type"] = "application/json"
        req = urllib.request.Request(
            self._base + path, data=body, method=method, headers=headers)
        try:
            with urllib.request.urlopen(req, timeout=self._http_timeout_s) as resp:
                return self._parse(resp.read())
        except TimeoutError as exc:
            raise GpuLeaseError(
                f"GPU governor timeout after {self._http_timeout_s:g}s",
                code="GPU_LEASE_GOVERNOR_TIMEOUT", retryable=True) from exc
        except urllib.error.HTTPError as exc:
            detail = ""
            try:
                root = json.loads(exc.read().decode("utf-8") or "{}")
                detail = str(root.get("message", ""))
            except Exception:  # noqa: BLE001 - 错误体不可解析时保留状态码
                pass
            retryable = exc.code >= 500 or exc.code == 429
            raise GpuLeaseError(
                f"GPU governor HTTP {exc.code}" + (f": {detail}" if detail else ""),
                code="GPU_LEASE_GOVERNOR_HTTP", retryable=retryable) from exc
        except urllib.error.URLError as exc:
            retryable = isinstance(exc.reason, TimeoutError)
            raise GpuLeaseError(
                f"GPU governor unavailable: {exc.reason}",
                code=("GPU_LEASE_GOVERNOR_TIMEOUT" if retryable
                      else "GPU_LEASE_GOVERNOR_UNAVAILABLE"),
                retryable=retryable) from exc

    def _headers(self, fencing_token: str | None = None) -> dict[str, str]:
        headers = {"X-Tenant-Id": str(self._tenant_id)}
        if self._internal_token:
            headers["X-Internal-Token"] = self._internal_token
        if fencing_token:
            headers["X-Gpu-Fencing-Token"] = fencing_token
        return headers

    @staticmethod
    def _parse(raw: bytes) -> dict:
        root = json.loads(raw.decode("utf-8") or "{}")
        if root.get("code", 0) != 0:
            raise GpuLeaseError(str(root.get("message", "GPU governor error")))
        data = root.get("data")
        return data if isinstance(data, dict) else {}
