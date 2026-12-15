"""批次任务安全点让出门。"""

from __future__ import annotations

import logging
import time
from collections.abc import Callable

from maas_runtime.qos import metrics
from maas_runtime.qos.client import QosClient, QosScope

logger = logging.getLogger(__name__)


class YieldGate:
    """在 step/chunk/rollout 安全点检查交互 demand，并有限让出。

    ``max_yield_s`` 是单次上限；``budget_s/window_s/cooldown_s`` 是累计保护，
    避免连续交互 demand 让同一批次任务反复让出而无法推进。
    """

    def __init__(self, client: QosClient, runtime_type: str,
                 scope: QosScope | None = None, *,
                 max_yield_s: float = 120.0,
                 poll_s: float = 0.5,
                 min_quantum_steps: int = 1,
                 budget_s: float = 180.0,
                 window_s: float = 900.0,
                 cooldown_s: float = 60.0,
                 cancel_check: Callable[[], bool] | None = None,
                 on_yield: Callable[[int | None], None] | None = None,
                 on_resume: Callable[[int | None], None] | None = None) -> None:
        self._client = client
        self._runtime_type = runtime_type
        self._scope = scope
        self._max_yield_s = max(0.0, float(max_yield_s))
        self._poll_s = max(0.05, float(poll_s))
        self._min_quantum = max(1, int(min_quantum_steps))
        self._budget = max(0.0, float(budget_s))
        self._window = max(1.0, float(window_s))
        self._cooldown = max(0.0, float(cooldown_s))
        self._cancel_check = cancel_check
        self._on_yield = on_yield
        self._on_resume = on_resume
        self._steps = 0
        self._yielding = False
        self._window_start = time.monotonic()
        self._yielded_in_window = 0.0
        self._blocked_until = 0.0

    @property
    def yielding(self) -> bool:
        """当前是否处于让出状态。"""
        return self._yielding

    def checkpoint(self, progress: int | None = None) -> bool:
        """安全点调用；返回本次是否发生让出。"""
        self._steps += 1
        now = time.monotonic()
        if now - self._window_start >= self._window:
            self._window_start = now
            self._yielded_in_window = 0.0
        if self._cancel_check is not None and self._cancel_check():
            self._resume(progress)
            return False
        if now < self._blocked_until or self._steps < self._min_quantum:
            return False
        if not self._client.active(scope=self._scope):
            self._resume(progress)
            return False
        if self._yielded_in_window >= self._budget:
            self._blocked_until = now + self._cooldown
            self._window_start = now
            self._yielded_in_window = 0.0
            logger.warning("[GPU QOS] yield budget reached runtime=%s cooldownS=%s",
                           self._runtime_type, self._cooldown)
            self._resume(progress)
            return False
        if not self._yielding:
            self._yielding = True
            self._callback(self._on_yield, progress)
            logger.info("[GPU QOS] yielding runtime=%s progress=%s",
                        self._runtime_type, progress)
        started = time.monotonic()
        remaining_budget = max(0.0, self._budget - self._yielded_in_window)
        limit = min(self._max_yield_s, remaining_budget)
        while (self._client.active(scope=self._scope)
               and not (self._cancel_check and self._cancel_check())
               and time.monotonic() - started < limit):
            time.sleep(self._poll_s)
        elapsed = time.monotonic() - started
        self._yielded_in_window += elapsed
        self._steps = 0
        metrics.observe_yield(self._runtime_type, elapsed)
        self._resume(progress)
        return True

    def _resume(self, progress: int | None) -> None:
        """结束让出并回调恢复（幂等）。"""
        if not self._yielding:
            return
        self._yielding = False
        self._callback(self._on_resume, progress)
        logger.info("[GPU QOS] resumed runtime=%s progress=%s",
                    self._runtime_type, progress)

    @staticmethod
    def _callback(callback: Callable[[int | None], None] | None,
                  progress: int | None) -> None:
        """回调失败不阻断批次。"""
        if callback is None:
            return
        try:
            callback(progress)
        except Exception:  # noqa: BLE001 - 观测回调不能影响任务
            logger.debug("[GPU QOS] callback failed", exc_info=True)
