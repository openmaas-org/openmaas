# AI-MaaS - AI Model as a Service Platform
# Copyright (c) 2026 清如许 <solomonxu@163.com>
# SPDX-License-Identifier: Apache-2.0

"""进度口径：已拉取量含既有文件、完成校准、速率排除种子。"""

from __future__ import annotations

import asyncio

from maas_runtime.progress import ProgressReporter


class FakeConnector:
    def __init__(self) -> None:
        self.calls: list[dict] = []

    async def report_progress(self, task_id, phase, progress, **kwargs):
        self.calls.append({"taskId": task_id, "phase": phase, "progress": progress, **kwargs})

    def last(self) -> dict:
        return self.calls[-1]


def test_seed_counts_and_finalize():
    conn = FakeConnector()
    total = 1000
    pr = ProgressReporter(conn, "t1", total, 2, throttle_s=0)
    # 已存在文件（跳过）计入
    pr.seed_resumed(600)
    asyncio.run(pr.flush(force=True))
    m = conn.last()["metrics"]
    assert m["downloadedBytes"] == 600
    assert m["reusedBytes"] == 600
    # 本次新增 300
    asyncio.run(pr.add_bytes(300))
    asyncio.run(pr.flush(force=True))
    assert conn.last()["metrics"]["downloadedBytes"] == 900
    # 完成校准 = 总量
    asyncio.run(pr.finalize())
    assert conn.last()["metrics"]["downloadedBytes"] == total
    assert conn.last()["progress"] == 100


def test_speed_excludes_seed(monkeypatch):
    import maas_runtime.progress as mod

    # 固定时间：首次（init）返回 0s，其后返回 1s → elapsed=1s
    st = {"t": 0.0}

    def mono() -> float:
        v = st["t"]
        st["t"] = 1.0
        return v

    monkeypatch.setattr(mod.time, "monotonic", mono)
    conn = FakeConnector()
    pr = ProgressReporter(conn, "t2", 1000, 1, throttle_s=0)
    pr.seed_resumed(900)            # 既有文件不计速率
    asyncio.run(pr.add_bytes(100))  # 本次新增
    asyncio.run(pr.flush(force=True))
    m = conn.last()["metrics"]
    assert m["reusedBytes"] == 900
    # 速率仅按本次新增 100/1s = 100（若含种子则为 1000）
    assert m["speedBps"] == 100


def test_monotonic_no_regress():
    """恢复重派时内部计数被重置为更小值，flush 仍上报单调高水位。"""
    conn = FakeConnector()
    pr = ProgressReporter(conn, "t3", 1000, 1, throttle_s=0)
    pr.seed_resumed(900)
    asyncio.run(pr.flush(force=True))
    assert conn.last()["metrics"]["downloadedBytes"] == 900
    # 模拟恢复：内部累计被重置为更小
    pr._downloaded = 100
    asyncio.run(pr.flush(force=True))
    assert conn.last()["metrics"]["downloadedBytes"] == 900


def test_file_progress_cache_is_bounded():
    """文件级进度缓存有界，最旧条目自动淘汰。"""
    conn = FakeConnector()
    pr = ProgressReporter(conn, "t5", 1000, 3, throttle_s=0)
    pr._max_files = 2
    for name in ("a", "b", "c"):
        pr.file_start(name, 100)
    assert list(pr._files.keys()) == ["b", "c"]


def test_seed_resumed_schedules_flush():
    """seed_resumed 在线程/循环上下文中会调度一次节流上报。"""
    async def run():
        conn = FakeConnector()
        pr = ProgressReporter(conn, "t4", 1000, 2, throttle_s=0)
        pr.seed_resumed(500)
        await asyncio.sleep(0.05)
        return conn

    conn = asyncio.run(run())
    assert conn.calls
    assert conn.last()["metrics"]["downloadedBytes"] >= 500
    assert conn.last()["metrics"]["reusedBytes"] >= 500
