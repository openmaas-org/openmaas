# AI-MaaS - AI Model as a Service Platform
# Copyright (c) 2026 清如许 <solomonxu@163.com>
# SPDX-License-Identifier: Apache-2.0

"""进度聚合与节流上报（通用）。

字节驱动口径，供 model-puller / dataset-importer 等运行时共用：
- 累计已传输字节（含续传/已存在复用字节），钳制不超总量；
- 速率仅按本次新增字节计算（排除复用种子）；
- 完成时 ``finalize`` 对齐总量，保证 100%；
- 计数器用 ``threading.Lock`` 保护，可安全地从工作线程调用同步方法
  （``seed_resumed``）与经事件循环调度的异步方法（``add_bytes``/``complete_file``）。
"""

from __future__ import annotations

import asyncio
import time
from collections import OrderedDict, deque

from maas_runtime.util import clamp_int_percent
from typing import Any

import threading


class ProgressReporter:
    """聚合字节/文件进度，按节流间隔经 WS 上报 TASK_PROGRESS。

    单调高水位：已传输量/文件数只增不减（恢复重派/乱序上报不回退），``finalize`` 只向上对齐。
    ``seed_resumed`` 线程安全且会调度一次节流上报，使「复用占多数」的恢复立即反映进度。
    """

    def __init__(self, connector: Any, task_id: str, total_bytes: int, total_files: int,
                 throttle_s: float, initial_bytes: int = 0, initial_files: int = 0) -> None:
        self._connector = connector
        self._task_id = task_id
        self._total_bytes = max(total_bytes, 1)
        self._total_files = total_files
        self._throttle = throttle_s
        self._downloaded = initial_bytes
        self._seeded = initial_bytes
        self._completed = initial_files
        # 单调高水位（公布值只增不减）
        self._max_downloaded = initial_bytes
        self._max_files = initial_files
        self._phase = "listing"
        self._last_sent = 0.0
        self._started = time.monotonic()
        self._lock = threading.Lock()
        # 文件级进度（有界；仅用于聚合与排障，任务结束释放）
        self._files: OrderedDict[str, dict[str, int]] = OrderedDict()
        self._max_files = 10000
        # 最近 5 秒的新鲜字节采样，用于滑动窗口速率
        self._rate_samples: deque[tuple[float, int]] = deque(maxlen=60)
        self._rate_samples.append((self._started, 0))
        self._last_rate = 0
        try:
            self._loop: asyncio.AbstractEventLoop | None = asyncio.get_running_loop()
        except RuntimeError:
            self._loop = None

    @property
    def task_id(self) -> str:
        """当前上报的任务 ID（供下载器日志使用）。"""
        return self._task_id

    async def add_bytes(self, count: int, file_key: str | None = None) -> None:
        """累加已传输字节并尝试节流上报；可同时更新文件级进度。"""
        with self._lock:
            self._downloaded += count
            self._max_downloaded = max(self._max_downloaded, self._downloaded)
            if file_key:
                self._touch_file(file_key)["downloaded"] += max(0, count)
        await self._maybe_flush()

    def file_start(self, file_key: str, total_bytes: int, resumed_bytes: int = 0) -> None:
        """登记文件级进度；容量有界，最旧条目自动淘汰。"""
        if not file_key:
            return
        with self._lock:
            self._files[file_key] = {
                "total": max(0, total_bytes),
                "downloaded": max(0, resumed_bytes),
                "resumed": max(0, resumed_bytes),
                "completed": 0,
            }
            self._files.move_to_end(file_key)
            while len(self._files) > self._max_files:
                self._files.popitem(last=False)

    def seed_resumed(self, resumed_bytes: int, file_key: str | None = None) -> None:
        """把已存在/续传字节计入进度（计入已拉取量，排除速率）；线程安全并调度上报。"""
        with self._lock:
            self._downloaded += resumed_bytes
            self._max_downloaded = max(self._max_downloaded, self._downloaded)
            self._seeded += resumed_bytes
            if file_key:
                state = self._touch_file(file_key)
                state["downloaded"] += max(0, resumed_bytes)
                state["resumed"] += max(0, resumed_bytes)
        self._schedule_flush()

    async def complete_file(self, file_key: str | None = None) -> None:
        """完成一个文件后更新计数。"""
        with self._lock:
            self._completed += 1
            self._max_files = max(self._max_files, self._completed)
            if file_key:
                self._touch_file(file_key)["completed"] = 1
        await self._maybe_flush()

    def clear(self) -> None:
        """任务结束后释放文件级缓存与速率样本。"""
        with self._lock:
            self._files.clear()
            self._rate_samples.clear()

    def _touch_file(self, file_key: str) -> dict[str, int]:
        """创建或刷新文件状态；调用方需持有锁。"""
        state = self._files.get(file_key)
        if state is None:
            state = {"total": 0, "downloaded": 0, "resumed": 0, "completed": 0}
            self._files[file_key] = state
        else:
            self._files.move_to_end(file_key)
        while len(self._files) > self._max_files:
            self._files.popitem(last=False)
        return state

    def _schedule_flush(self) -> None:
        """从任意线程调度一次节流上报（供同步的 seed_resumed 使用）。"""
        if self._loop is None or self._loop.is_closed():
            return
        if time.monotonic() - self._last_sent < self._throttle:
            return
        try:
            asyncio.run_coroutine_threadsafe(self.flush(force=False), self._loop)
        except RuntimeError:
            pass

    async def set_phase(self, phase: str) -> None:
        """切换阶段并强制上报。"""
        self._phase = phase
        await self.flush(force=True)

    async def _maybe_flush(self) -> None:
        if time.monotonic() - self._last_sent >= self._throttle:
            await self.flush(force=False)

    async def finalize(self) -> None:
        """完成校准：已传输量对齐总量并强制上报（保证 100%）。"""
        with self._lock:
            self._downloaded = self._total_bytes
            self._max_downloaded = self._total_bytes
            self._completed = max(self._completed, self._total_files)
            self._max_files = max(self._max_files, self._completed)
        await self.flush(force=True)
        self.clear()

    async def flush(self, force: bool) -> None:
        """上报一次进度（force=True 时忽略节流）；使用单调高水位，杜绝回退。"""
        with self._lock:
            done, files, seeded = self._max_downloaded, self._max_files, self._seeded
        done = min(done, self._total_bytes)  # 钳制：累计不超过任务总量（重派/续传防超量）
        progress = 100 if done >= self._total_bytes else min(99, clamp_int_percent(done, self._total_bytes))
        speed, sampled_at = self._rate(done, seeded)
        await self._connector.report_progress(
            self._task_id, self._phase, progress,
            step=files, total_steps=self._total_files,
            metrics={
                "downloadedBytes": done,
                "totalBytes": self._total_bytes,
                "freshBytes": max(0, done - min(seeded, done)),
                "completedFiles": files,
                "totalFiles": self._total_files,
                "speedBps": speed,
                "sampledAt": sampled_at,
                "reusedBytes": min(seeded, done),
            },
            eta_seconds=self._eta(done, speed))
        self._last_sent = time.monotonic()

    def _rate(self, done: int, seeded: int = 0) -> tuple[int, int]:
        """最近 5 秒滑动窗口速率；只使用本次新增字节（排除复用）。"""
        now = time.monotonic()
        fresh = max(done - seeded, 0)
        self._rate_samples.append((now, fresh))
        cutoff = now - 5.0
        while len(self._rate_samples) > 2 and self._rate_samples[1][0] < cutoff:
            self._rate_samples.popleft()
        first = self._rate_samples[0]
        elapsed = now - first[0]
        if elapsed >= 1.0:
            rate = max(0, fresh - first[1]) / elapsed
            # 忽略非有限/异常大值（防止时间源异常）
            if rate >= 0 and rate < 1e12:
                self._last_rate = int(rate)
        return self._last_rate, int(time.time() * 1000)

    def _eta(self, done: int, speed: int) -> int:
        if speed <= 0:
            return 0
        return int((self._total_bytes - done) / speed)
