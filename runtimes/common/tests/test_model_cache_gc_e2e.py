# AI-MaaS - AI Model as a Service Platform
# Copyright (c) 2026 清如许 <solomonxu@163.com>
# SPDX-License-Identifier: Apache-2.0

"""共享模型缓存 GC 实际淘汰测试：临时目录 + 真实文件删除。"""

from __future__ import annotations

import os
import time
from pathlib import Path

from maas_runtime.model_cache import ModelCache
from maas_runtime.model_cache_gc import ModelCacheGC


class _Fetcher:
    """最小下载器：按 URI 生成固定大小的模型文件。"""

    def __init__(self, size: int) -> None:
        self.size = size

    def download(self, uri: str, dest_dir: str | Path) -> Path:
        dest = Path(dest_dir)
        dest.mkdir(parents=True, exist_ok=True)
        (dest / "model.bin").write_bytes(b"x" * self.size)
        (dest / "config.json").write_text("{}", encoding="utf-8")
        return dest


def _entry(cache: ModelCache, uri: str) -> Path:
    return cache.ensure(uri, "base", base_digest="sha256:" + uri.rsplit("/", 2)[-2])


def _age(path: Path, days: int) -> None:
    ts = time.time() - days * 86400
    os.utime(path / ".last-used", (ts, ts))


def test_gc_ttl_really_deletes_and_emits_event(tmp_path: Path) -> None:
    cache = ModelCache(tmp_path, _Fetcher(1024), tenant_id=0)
    old = _entry(cache, "s3://bucket/base/old/")
    keep = _entry(cache, "s3://bucket/base/keep/")
    _age(old, 3)
    events: list[tuple] = []

    gc = ModelCacheGC(cache, max_bytes=10 ** 12, base_ttl_days=1,
                      adapter_ttl_days=1, high_watermark=100, low_watermark=99,
                      on_evict=lambda reason, entries, reclaimed: events.append(
                          (reason, entries, reclaimed)))
    result = gc.run_once()

    assert not old.exists()
    assert keep.exists()
    assert result["entries"] == 1
    assert events and events[0][0] == "ttl"


def test_gc_lru_really_deletes_and_emits_event(tmp_path: Path) -> None:
    cache = ModelCache(tmp_path, _Fetcher(1024), tenant_id=0)
    first = _entry(cache, "s3://bucket/base/a/")
    second = _entry(cache, "s3://bucket/base/b/")
    _age(first, 1)
    total = sum(int(item["sizeBytes"]) for item in cache.entries())
    events: list[tuple] = []

    gc = ModelCacheGC(cache, max_bytes=max(1, total - 1), base_ttl_days=0,
                      adapter_ttl_days=0, high_watermark=100, low_watermark=100,
                      on_evict=lambda reason, entries, reclaimed: events.append(
                          (reason, entries, reclaimed)))
    result = gc.run_once()

    assert not first.exists()
    assert second.exists()
    assert result["entries"] == 1
    assert events and events[0][0] == "pressure"
