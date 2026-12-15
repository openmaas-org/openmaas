"""运行时作业看门狗（通用）：在业务日志静默期向 stdout 补发心跳日志。

背景：ROCm/GPU 首次 rollout 或 kernel 即时编译（triton/MIOpen）期间，主线程阻塞在
C++/HIP 调用中，Python 层长时间不产生任何 stdout；node-agent 读取 docker 日志流的
客户端读超时（`MAAS_AGENT_DOCKER_TIMEOUT`，默认 3600s，历史默认 60s）可能因此触发，
造成误判。本模块供 trainer / inference-worker / compressor 等**长时作业运行时**复用，仅用于「防静默误杀」，**不是健康检查**：它不判断训练是否卡死，也不
参与重试/终态决策（重试与终态归编排器，见 ADR-0013/0015）。

边界（务必知悉）：
- 覆盖：主线程忙于计算（含 C 扩展内核编译）而无业务日志的空窗；
- 不覆盖：Python 级死锁（GIL 长期不释放）、SIGSTOP、OOM kill、线程自身异常、stdout 未 flush；
- 仅主进程（rank0）启动，避免多 rank 刷屏。
"""

from __future__ import annotations

import os
import random
import threading
import time
from typing import Optional

from typing import Protocol


class _LogSink(Protocol):
    """最小日志出口协议：任何提供 log(level, message) 的发射器均可（如 JobEmitter）。"""

    def log(self, level: str, message: str, **kwargs: object) -> None: ...


class ActivityClock:
    """共享活动时钟：主循环在真实产出日志/进度时更新，看门狗只读。"""

    def __init__(self) -> None:
        self._lock = threading.Lock()
        self._ts = time.monotonic()
        self._phase = "startup"

    def touch(self, phase: Optional[str] = None) -> None:
        """标记一次业务活动（可同时更新阶段）。"""
        with self._lock:
            self._ts = time.monotonic()
            if phase:
                self._phase = phase

    def snapshot(self) -> tuple[str, float]:
        """返回 (当前阶段, 距上次业务的静默秒数)。"""
        with self._lock:
            return self._phase, time.monotonic() - self._ts


def watchdog_interval() -> float:
    """心跳间隔秒（MAAS_WATCHDOG_INTERVAL，默认 18；<=0 表示禁用）。"""
    try:
        return float(os.environ.get("MAAS_WATCHDOG_INTERVAL", "18"))
    except (TypeError, ValueError):
        return 18.0


def start_watchdog(
    emitter: "_LogSink",
    clock: ActivityClock,
    interval: Optional[float] = None,
    jitter: float = 3.0,
) -> Optional[threading.Event]:
    """启动看门狗线程；返回停止事件（禁用时返回 None）。

    心跳间隔叠加 ±jitter 抖动，避免多作业节拍对齐；线程内异常一律吞掉，避免线程静默
    死掉后无人知晓（看门狗只补日志，不应影响主流程）。
    """
    step = watchdog_interval() if interval is None else interval
    if step <= 0:
        return None

    stop = threading.Event()

    def _run() -> None:
        while not stop.wait(step + random.uniform(-jitter, jitter)):
            try:
                phase, since = clock.snapshot()
                emitter.log("DEBUG", f"watchdog alive phase={phase} since_sec={int(since)}")
            except Exception:  # noqa: BLE001 - 看门狗自身异常不得影响主流程
                pass

    thread = threading.Thread(target=_run, name="maas-watchdog", daemon=True)
    thread.start()
    return stop
