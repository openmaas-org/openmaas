# AI-MaaS - AI Model as a Service Platform
# Copyright (c) 2026 清如许 <solomonxu@163.com>
# SPDX-License-Identifier: Apache-2.0

"""inference-worker 运行状态（供健康检查与 OpenAI 端点共享）。

三层健康语义：
- live/startup：进程与关键依赖已初始化（容器启动即可用）；
- ready：模型已加载并可接流量（P1 预留 ``model_loaded``，P2 加载完成后置位）。
"""

from __future__ import annotations

import threading
import time
from datetime import datetime, timezone
from typing import Any

from maas_runtime.worker_metrics import WorkerMetrics
from inference_worker.service import InferenceService


class WorkerState:
    """进程级共享状态（线程安全）。"""

    def __init__(self, metrics: WorkerMetrics | None = None) -> None:
        self._lock = threading.Lock()
        self._metrics = metrics
        self._service: InferenceService | None = None
        self._backend: str | None = None
        self._device: str | None = None
        self._error: str | None = None
        self._started_at = time.time()
        self._initialized = False
        self._inflight = 0
        self._model_id = ""
        # GPU 任务占用自上报（M1-④）：最近一次请求时间
        self._last_active_at: str = datetime.now(timezone.utc).isoformat()
        if self._metrics is not None:
            self._metrics.set_state("COLD")

    def touch(self) -> None:
        """刷新最近活跃时间（每次推理请求调用）。"""
        with self._lock:
            self._last_active_at = datetime.now(timezone.utc).isoformat()
            model_id = self._model_id
        if self._metrics is not None:
            self._metrics.touch(model_id)
            self._metrics.set_idle(0, model_id)

    def request_started(self) -> None:
        """记录一个真实推理请求开始（仅观测，不参与卸载决策）。"""
        with self._lock:
            self._inflight += 1
            inflight = self._inflight
        self.touch()
        if self._metrics is not None:
            self._metrics.set_inflight(inflight)

    def request_finished(self) -> None:
        """记录一个真实推理请求结束。"""
        with self._lock:
            self._inflight = max(0, self._inflight - 1)
            inflight = self._inflight
        self.touch()
        if self._metrics is not None:
            self._metrics.set_inflight(inflight)

    @property
    def inflight_requests(self) -> int:
        """当前真实在途推理请求数（空闲卸载保护）。"""
        with self._lock:
            return self._inflight

    @property
    def last_active_at(self) -> str:
        with self._lock:
            return self._last_active_at

    def idle_seconds(self) -> float:
        """距最近活跃的秒数（M2 空闲判定）。"""
        with self._lock:
            last = self._last_active_at
        try:
            from datetime import datetime, timezone

            return max(0.0, (datetime.now(timezone.utc)
                             - datetime.fromisoformat(last)).total_seconds())
        except ValueError:
            return 0.0

    # ---------- 生命周期 ----------
    def mark_initialized(self) -> None:
        """关键依赖初始化完成（startup 探针通过）。"""
        with self._lock:
            self._initialized = True

    def mark_loaded(self, service: InferenceService, backend: str, device: str) -> None:
        """模型加载完成（readiness 通过）；重置空闲计时基线。"""
        with self._lock:
            self._service = service
            self._backend = backend
            self._device = device
            self._model_id = service.model_id if service is not None else ""
            self._error = None
            self._last_active_at = datetime.now(timezone.utc).isoformat()
            model_id = self._model_id
        if self._metrics is not None:
            self._metrics.set_state("LOADED", model_id, "", backend)
            self._metrics.touch(model_id)
            self._metrics.set_inflight(0)

    def mark_unloaded(self, error: str | None = None) -> None:
        """卸载/失败（readiness 失败）。"""
        with self._lock:
            self._service = None
            self._backend = None
            self._device = None
            self._model_id = ""
            self._error = error
            self._inflight = 0
        if self._metrics is not None:
            self._metrics.set_state("COLD")
            self._metrics.set_inflight(0)

    # ---------- 查询 ----------
    @property
    def service(self) -> InferenceService | None:
        with self._lock:
            return self._service

    @property
    def model_loaded(self) -> bool:
        with self._lock:
            return self._service is not None

    def publish_metrics(self) -> None:
        """周期性刷新 idle/timestamp/显存指标（Phase 0 只观测）。"""
        if self._metrics is None:
            return
        with self._lock:
            model_id = self._model_id
            loaded = self._service is not None
        idle = round(self.idle_seconds(), 1)
        self._metrics.set_idle(idle, model_id)
        if loaded:
            try:
                import torch  # noqa: PLC0415
                if torch.cuda.is_available():
                    self._metrics.set_memory(
                        torch.cuda.memory_allocated(), torch.cuda.memory_reserved(),
                        source="worker_parent")
            except Exception:  # noqa: BLE001 - 指标失败不影响推理
                pass

    def live(self) -> dict[str, Any]:
        """基础存活。"""
        return {"status": "alive", "uptimeSeconds": round(time.time() - self._started_at, 1)}

    def startup(self) -> dict[str, Any]:
        """启动宽限探针：关键依赖是否初始化。"""
        with self._lock:
            initialized = self._initialized
        return {"status": "ok" if initialized else "initializing",
                "initialized": initialized}

    def ready(self) -> tuple[bool, dict[str, Any]]:
        """就绪探针：模型是否已加载（MinIO 可达性为可选校验）。"""
        with self._lock:
            loaded = self._service is not None
            detail = {
                "modelLoaded": loaded,
                "backend": self._backend,
                "device": self._device,
                "error": self._error,
            }
        return loaded, detail
