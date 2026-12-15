# AI-MaaS - AI Model as a Service Platform
# Copyright (c) 2026 清如许 <solomonxu@163.com>
# SPDX-License-Identifier: Apache-2.0

"""组件日志本地存储：/var/log/maas/<name>/{stdout,stderr}.log，按天轮转保留 N 天。"""

from __future__ import annotations

import logging
import re
import time
from pathlib import Path

logger = logging.getLogger(__name__)

_LEVEL_RE = re.compile(r"\b(TRACE|DEBUG|INFO|WARN|WARNING|ERROR|FATAL)\b", re.IGNORECASE)


class LogStore:
    """组件日志读写与检索。"""

    def __init__(self, root: str = "/var/log/maas", retention_days: int = 7) -> None:
        self._root = Path(root)
        self._retention_days = retention_days

    def component_dir(self, name: str) -> Path:
        d = self._root / name
        d.mkdir(parents=True, exist_ok=True)
        return d

    def append(self, name: str, stream: str, line: str) -> None:
        """追加一行日志。"""
        path = self.component_dir(name) / f"{stream}.log"
        with path.open("a", encoding="utf-8") as fh:
            fh.write(line.rstrip("\n") + "\n")

    def tail(self, name: str, lines: int = 200) -> list[str]:
        """返回最后 N 行（stdout+stderr 合并按文件顺序）。"""
        result: list[str] = []
        for stream in ("stdout", "stderr"):
            path = self._root / name / f"{stream}.log"
            if not path.exists():
                continue
            content = path.read_text(encoding="utf-8", errors="replace").splitlines()
            result.extend(content[-lines:])
        return result[-lines:]

    def search(self, name: str, keyword: str | None = None, level: str | None = None,
               start: float | None = None, end: float | None = None,
               page: int = 1, size: int = 100) -> tuple[list[str], int]:
        """按关键字/级别/时间范围检索（分页）。返回 (当前页, 总数)。"""
        matched: list[str] = []
        for stream in ("stdout", "stderr"):
            path = self._root / name / f"{stream}.log"
            if not path.exists():
                continue
            if start is not None and path.stat().st_mtime < start:
                continue
            if end is not None and path.stat().st_mtime > end:
                continue
            for line in path.read_text(encoding="utf-8", errors="replace").splitlines():
                if keyword and keyword.lower() not in line.lower():
                    continue
                if level:
                    m = _LEVEL_RE.search(line)
                    if not m or m.group(1).upper() != level.upper():
                        continue
                matched.append(line)
        total = len(matched)
        start_idx = max(0, (page - 1) * size)
        return matched[start_idx:start_idx + size], total

    def cleanup(self, now: float | None = None) -> int:
        """删除超过保留期的日志文件，返回删除数。"""
        cutoff = (now or time.time()) - self._retention_days * 86400
        removed = 0
        if not self._root.exists():
            return 0
        for path in self._root.glob("*/*.log"):
            try:
                if path.stat().st_mtime < cutoff:
                    path.unlink()
                    removed += 1
            except Exception as ex:  # noqa: BLE001
                logger.debug("cleanup failed %s: %s", path, ex)
        return removed
