# AI-MaaS - AI Model as a Service Platform
# Copyright (c) 2026 清如许 <solomonxu@163.com>
# SPDX-License-Identifier: Apache-2.0

"""训练指标上报辅助：统一字段、节流与最后一帧保留。"""

from __future__ import annotations

import time
from typing import Any, Callable, Mapping


def extract_hf_metrics(logs: Mapping[str, Any] | None) -> dict[str, Any]:
    """从 HF Trainer on_log 字典提取统一指标键。"""
    out: dict[str, Any] = {}
    for src, dst in (("loss", "loss"), ("learning_rate", "learningRate"),
                     ("grad_norm", "gradNorm"), ("epoch", "epoch")):
        if logs and logs.get(src) is not None:
            out[dst] = logs[src]
    return out


class MetricsReporter:
    """按时间节流上报训练指标，避免逐 step 刷屏。"""

    @classmethod
    def from_emitter(cls, emitter: Any, **kwargs: Any) -> "MetricsReporter":
        """适配 JobEmitter（phase/percent/step/total_steps/metrics）。"""
        def progress(phase: str, percent: int, step: int, total: int,
                     metrics: dict[str, Any]) -> None:
            emitter.progress(phase, percent, step=step, total_steps=total, metrics=metrics)
        return cls(progress, **kwargs)

    def __init__(self, progress: Callable[..., None] | None, *,
                 base: int = 10, span: int = 70, min_interval: float = 0.5) -> None:
        self._progress = progress
        self._base = max(0, int(base))
        self._span = max(0, int(span))
        self._min_interval = max(0.0, float(min_interval))
        self._last_ts = 0.0
        self._last_step = -1
        self._last: tuple[int, int, dict[str, Any]] | None = None

    def report(self, step: int, total: int, metrics: Mapping[str, Any] | None = None,
               *, force: bool = False) -> None:
        """上报一次指标；force=True 时跳过节流（结束/取消/epoch 边界）。"""
        if self._progress is None:
            return
        now = time.monotonic()
        step = int(step or 0)
        total = int(total or 0)
        payload = {k: v for k, v in (metrics or {}).items() if v is not None}
        if not payload:
            return
        if not force and step == self._last_step:
            return
        if not force and self._last_ts and now - self._last_ts < self._min_interval:
            return
        percent = self._base
        if total > 0:
            percent = self._base + int(self._span * min(max(step / total, 0.0), 1.0))
        try:
            self._progress("train", percent, step, total, payload)
        except Exception:  # noqa: BLE001 - 指标失败不影响训练
            return
        self._last_ts = now
        self._last_step = step
        self._last = (step, total, payload)

    def flush(self) -> None:
        """强制补发最后一帧（用于结束/取消/异常前）。"""
        if self._last is not None:
            step, total, payload = self._last
            self.report(step, total, payload, force=True)
