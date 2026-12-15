# AI-MaaS - AI Model as a Service Platform
# Copyright (c) 2026 清如许 <solomonxu@163.com>
# SPDX-License-Identifier: Apache-2.0

"""在途任务登记：供取消与 NODE_REGISTER 重连对账。"""

from __future__ import annotations

import asyncio
from dataclasses import dataclass, field


@dataclass
class RunningTask:
    """一个在途任务的本地状态。"""

    cancel_event: asyncio.Event = field(default_factory=asyncio.Event)
    phase: str = "pending"
    progress: int = 0


class TaskRegistry:
    """taskId → RunningTask 的并发安全登记表。"""

    def __init__(self) -> None:
        self._tasks: dict[str, RunningTask] = {}

    def add(self, task_id: str) -> bool:
        """登记任务；已存在返回 False（幂等拒绝重复下发）。"""
        if task_id in self._tasks:
            return False
        self._tasks[task_id] = RunningTask()
        return True

    def get(self, task_id: str) -> RunningTask | None:
        return self._tasks.get(task_id)

    def remove(self, task_id: str) -> None:
        self._tasks.pop(task_id, None)

    def items(self) -> list[tuple[str, RunningTask]]:
        return list(self._tasks.items())
