# AI-MaaS - AI Model as a Service Platform
# Copyright (c) 2026 清如许 <solomonxu@163.com>
# SPDX-License-Identifier: Apache-2.0

"""推理模型共享缓存 GC：TTL、LRU、容量与磁盘水位。"""

from __future__ import annotations

import logging
import os
import shutil
import time
from collections.abc import Callable
from pathlib import Path
from typing import Any

from maas_runtime.model_cache import ModelCache

logger = logging.getLogger(__name__)

_TMP_TTL_SECONDS = 3600


class ModelCacheGC:
    """按最近使用时间回收 base/lora 缓存，保护当前加载模型。"""

    def __init__(self, cache: ModelCache, *,
                 max_bytes: int,
                 ttl_days: int | None = None,
                 base_ttl_days: int | None = None,
                 adapter_ttl_days: int | None = None,
                 high_watermark: int,
                 low_watermark: int,
                 protected_paths: Callable[[], set[str]] | None = None,
                 is_busy: Callable[[], bool] | None = None,
                 on_evict: Callable[[str, int, int], None] | None = None) -> None:
        self._cache = cache
        self._max_bytes = max(0, max_bytes)
        fallback = 14 if ttl_days is None else ttl_days
        base_ttl = max(0, base_ttl_days if base_ttl_days is not None else fallback) * 86400
        self._ttl_seconds = {
            "base": base_ttl,
            "nsfw": base_ttl,
            "lora": max(0, adapter_ttl_days if adapter_ttl_days is not None else fallback) * 86400,
        }
        self._high = min(100, max(1, high_watermark))
        self._low = min(self._high, max(1, low_watermark))
        self._protected_paths = protected_paths or (lambda: set())
        self._is_busy = is_busy or (lambda: False)
        self._on_evict = on_evict or (lambda reason, entries, reclaimed: None)

    def run_once(self) -> dict[str, int]:
        """执行一次 GC；返回删除数量与释放字节数。"""
        if self._is_busy():
            logger.info("[MODEL CACHE GC] skip: worker busy")
            return {"entries": 0, "tmp": 0, "bytes": 0}
        protected = {os.path.realpath(path) for path in self._protected_paths()}
        tmp_removed = self._cleanup_tmp()
        now = time.time()
        deleted = 0
        reclaimed = 0
        for entry in sorted(self._cache.entries(), key=lambda item: item["lastUsed"]):
            if not self._eligible(entry, protected):
                continue
            ttl_seconds = self._ttl_seconds.get(str(entry["kind"]), 0)
            if ttl_seconds and now - float(entry["lastUsed"]) > ttl_seconds:
                reclaimed += self._cache.delete(entry["path"])
                deleted += 1
        entries = self._cache.entries()
        total = sum(int(item["sizeBytes"]) for item in entries)
        usage = _usage_percent(self._cache.root)
        if total <= self._max_bytes and usage < self._high:
            self._log_summary(deleted, tmp_removed, reclaimed, total, usage, "ok")
            self._notify_evict(deleted, reclaimed, "ttl")
            return {"entries": deleted, "tmp": tmp_removed, "bytes": reclaimed}
        target = int(self._max_bytes * self._low / 100)
        for entry in sorted(entries, key=lambda item: item["lastUsed"]):
            if total <= target and usage < self._low:
                break
            if not self._eligible(entry, protected):
                continue
            size = int(entry["sizeBytes"])
            released = self._cache.delete(entry["path"])
            reclaimed += released
            total -= size
            deleted += 1
            usage = _usage_percent(self._cache.root)
        self._log_summary(deleted, tmp_removed, reclaimed, total, usage, "pressure")
        self._notify_evict(deleted, reclaimed, "pressure")
        return {"entries": deleted, "tmp": tmp_removed, "bytes": reclaimed}

    def _notify_evict(self, entries: int, reclaimed: int, reason: str) -> None:
        """仅在发生淘汰时回调，避免正常 GC 空转产生事件。"""
        if entries <= 0:
            return
        try:
            self._on_evict(reason, entries, reclaimed)
        except Exception:  # noqa: BLE001 - 遥测失败不影响 GC
            logger.warning("[MODEL CACHE GC] eviction telemetry failed", exc_info=True)

    def _eligible(self, entry: dict[str, Any], protected: set[str]) -> bool:
        path = os.path.realpath(entry["path"])
        if path in protected:
            return False
        if self._cache.has_active_lease(path):
            return False
        return not self._cache.has_lock(str(entry["kind"]), str(entry["key"]))

    def _cleanup_tmp(self) -> int:
        removed = 0
        if not self._cache.root.is_dir():
            return removed
        cutoff = time.time() - _TMP_TTL_SECONDS
        for tmp in self._cache.root.rglob(".tmp-*"):
            try:
                if tmp.is_dir() and tmp.stat().st_mtime < cutoff:
                    shutil.rmtree(tmp, ignore_errors=True)
                    removed += 1
            except OSError:
                pass
        return removed

    def _log_summary(self, entries: int, tmp: int, reclaimed: int,
                     total: int, usage: float, reason: str) -> None:
        if entries or tmp:
            logger.info("[MODEL CACHE GC] reason=%s entries=%s tmp=%s reclaimed=%sMB "
                        "cache=%sMB disk=%s%%",
                        reason, entries, tmp, reclaimed // (1024 * 1024),
                        total // (1024 * 1024), round(usage, 1))


def _usage_percent(path: Path) -> float:
    try:
        usage = shutil.disk_usage(path)
    except OSError:
        return 0.0
    return usage.used * 100.0 / max(1, usage.total)
