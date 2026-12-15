# AI-MaaS - AI Model as a Service Platform
# Copyright (c) 2026 清如许 <solomonxu@163.com>
# SPDX-License-Identifier: Apache-2.0

"""vLLM 子进程日志采集：tail entrypoint tee 出的有界日志文件。

entrypoint 将容器 stdout/stderr 同时写入文件，vLLM EngineCore 子进程继承 fd，
因此其日志也会进入该文件；本模块只回传非 inference_worker 自身日志，避免重复。
"""

from __future__ import annotations

import asyncio
import logging
import re
from datetime import datetime
from pathlib import Path
from typing import Any

logger = logging.getLogger(__name__)

_LEVEL_RE = re.compile(r"\b(DEBUG|INFO|WARNING|WARN|ERROR|CRITICAL)\b")
_ANSI_RE = re.compile(r"\x1b\[[0-9;]*m")
_MAX_LINE = 4000
_MAX_LINES_PER_FLUSH = 50


async def tail_child_logs(path: Path, connector: Any, task_id: str,
                          interval_s: float = 0.5) -> None:
    """持续 tail 日志文件并上报 TASK_LOG，直到任务被取消。"""
    position = 0
    try:
        if path.exists():
            position = path.stat().st_size
        while True:
            await asyncio.sleep(max(0.2, interval_s))
            if not path.exists():
                continue
            size = path.stat().st_size
            if size < position:
                position = 0
            if size == position:
                continue
            lines: list[str] = []
            with path.open("rb") as handle:
                handle.seek(position)
                while len(lines) < _MAX_LINES_PER_FLUSH:
                    raw = handle.readline()
                    if not raw:
                        break
                    position = handle.tell()
                    line = _ANSI_RE.sub("", raw.decode("utf-8", errors="replace")).rstrip("\n")
                    if _should_forward(line):
                        lines.append(line)
            if lines:
                await _flush(connector, task_id, lines)
    except asyncio.CancelledError:
        raise
    except Exception as exc:  # noqa: BLE001 - 日志采集失败不影响推理
        logger.warning("[INFER CHILD LOG] tail failed taskId=%s error=%s", task_id, exc)


def _should_forward(line: str) -> bool:
    """过滤空行与 worker 自身日志（生命周期日志已显式上报）。"""
    if not line.strip():
        return False
    return " inference_worker." not in line


async def _flush(connector: Any, task_id: str, lines: list[str]) -> None:
    """批量上报，避免高频小消息压垮 WS。"""
    reporter = getattr(connector, "report_log", None)
    if reporter is None:
        return
    for line in lines:
        timestamp = datetime.now().strftime("%Y-%m-%d %H:%M:%S")
        await reporter(task_id, _level_of(line), f"{timestamp} {line[-_MAX_LINE:]}")


def _level_of(line: str) -> str:
    """从日志行提取级别。"""
    match = _LEVEL_RE.search(line)
    if not match:
        return "INFO"
    level = match.group(1)
    if level == "WARNING":
        return "WARN"
    if level == "CRITICAL":
        return "ERROR"
    return level
