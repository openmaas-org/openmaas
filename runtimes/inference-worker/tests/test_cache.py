# AI-MaaS - AI Model as a Service Platform
# Copyright (c) 2026 清如许 <solomonxu@163.com>
# SPDX-License-Identifier: Apache-2.0

"""共享模型缓存与 GC 单测。"""

from __future__ import annotations

import json
import os
import time
from pathlib import Path

import pytest

from inference_worker.cache_gc import ModelCacheGC
from inference_worker.loader import ModelLoader


class _FakeFetcher:
    def __init__(self, files: dict[str, bytes], manifests: dict[str, dict] | None = None) -> None:
        self.files = files
        self.manifests = manifests or {}
        self.calls: list[tuple[str, str]] = []

    def read_bytes(self, uri: str, name: str) -> bytes:
        manifest = self.manifests.get(uri)
        if manifest is None:
            raise FileNotFoundError(name)
        return json.dumps(manifest).encode("utf-8")

    def download(self, uri: str, dest_dir: str | Path) -> Path:
        self.calls.append((uri, str(dest_dir)))
        dest = Path(dest_dir)
        dest.mkdir(parents=True, exist_ok=True)
        for name, content in self.files.items():
            target = dest / name
            target.parent.mkdir(parents=True, exist_ok=True)
            target.write_bytes(content)
        return dest


def test_same_base_uri_reuses_shared_cache(tmp_path: Path) -> None:
    fetcher = _FakeFetcher({"config.json": b"{}"})
    loader = ModelLoader(fetcher, tmp_path, tenant_id=0)

    first = loader.ensure_base_model_local("s3://bucket/base/1/main/", "ep1")
    second = loader.ensure_base_model_local("s3://bucket/base/1/main/", "ep2")

    assert first == second
    assert "/cache/v1/base/0/" in first
    assert len(fetcher.calls) == 1


def test_manifest_change_creates_new_cache_entry(tmp_path: Path) -> None:
    uri = "s3://bucket/base/1/main/"
    fetcher = _FakeFetcher(
        {"config.json": b"{}", "model.bin": b"abc"},
        {uri: {"revision": "a", "files": [{"path": "config.json", "size": 2},
                                          {"path": "model.bin", "size": 3}]}})
    loader = ModelLoader(fetcher, tmp_path, tenant_id=0)
    first = loader.ensure_base_model_local(uri, "ep1")

    fetcher.manifests[uri] = {"revision": "b", "files": [
        {"path": "config.json", "size": 2}, {"path": "model.bin", "size": 3}]}
    second = loader.ensure_base_model_local(uri, "ep2")

    assert first != second
    assert len(fetcher.calls) == 2


def test_gc_removes_expired_and_protects_loaded(tmp_path: Path) -> None:
    fetcher = _FakeFetcher({"config.json": b"{}"})
    loader = ModelLoader(fetcher, tmp_path, tenant_id=0)
    old = Path(loader.ensure_base_model_local("s3://bucket/base/old/", "ep1"))
    keep = Path(loader.ensure_lora_local("s3://bucket/lora/keep/", "ep1"))
    old_ts = time.time() - 3 * 86400
    os.utime(old / ".last-used", (old_ts, old_ts))

    gc = ModelCacheGC(loader.cache, max_bytes=10 ** 12, ttl_days=1,
                      high_watermark=100, low_watermark=99,
                      protected_paths=lambda: {str(keep)})
    result = gc.run_once()

    assert not old.exists()
    assert keep.exists()
    assert result["entries"] == 1


def test_gc_size_pressure_removes_lru(tmp_path: Path) -> None:
    fetcher = _FakeFetcher({"config.json": b"{}"})
    loader = ModelLoader(fetcher, tmp_path, tenant_id=0)
    first = Path(loader.ensure_base_model_local("s3://bucket/base/a/", "ep1"))
    second = Path(loader.ensure_base_model_local("s3://bucket/base/b/", "ep1"))
    old_ts = time.time() - 3600
    os.utime(first / ".last-used", (old_ts, old_ts))

    entries = loader.cache.entries()
    total = sum(int(item["sizeBytes"]) for item in entries)
    gc = ModelCacheGC(loader.cache, max_bytes=max(1, total - 1), ttl_days=0,
                      high_watermark=100, low_watermark=100)
    gc.run_once()

    assert not first.exists()
    assert second.exists()


def test_base_digest_shared_across_uris(tmp_path: Path) -> None:
    fetcher = _FakeFetcher({"config.json": b"{}"})
    loader = ModelLoader(fetcher, tmp_path, tenant_id=0)

    first = loader.ensure_base_model_local(
        "s3://bucket/base/mirror-a/", "ep1", base_digest="sha256:base")
    second = loader.ensure_base_model_local(
        "s3://bucket/base/mirror-b/", "ep2", base_digest="sha256:base")

    assert first == second
    assert len(fetcher.calls) == 1


def test_lora_digest_binds_base_and_adapter(tmp_path: Path) -> None:
    fetcher = _FakeFetcher({"adapter_config.json": b"{}"})
    loader = ModelLoader(fetcher, tmp_path, tenant_id=0)
    uri = "s3://bucket/lora/main/"

    first = loader.ensure_lora_local(
        uri, "ep1", base_digest="sha256:base-a", adapter_digest="sha256:lora")
    second = loader.ensure_lora_local(
        uri, "ep2", base_digest="sha256:base-a", adapter_digest="sha256:lora")
    third = loader.ensure_lora_local(
        uri, "ep3", base_digest="sha256:base-b", adapter_digest="sha256:lora")

    assert first == second
    assert first != third
    assert len(fetcher.calls) == 2


def test_lora_adapter_digest_requires_base_digest(tmp_path: Path) -> None:
    loader = ModelLoader(_FakeFetcher({"adapter_config.json": b"{}"}), tmp_path)

    with pytest.raises(ValueError, match="requires base_digest"):
        loader.ensure_lora_local("s3://bucket/lora/main/", "ep1",
                                 adapter_digest="sha256:lora")
    with pytest.raises(ValueError, match="requires adapter_digest"):
        loader.ensure_lora_local("s3://bucket/lora/main/", "ep1",
                                 base_digest="sha256:base")


def test_gc_uses_per_kind_ttl(tmp_path: Path) -> None:
    fetcher = _FakeFetcher({"config.json": b"{}"})
    loader = ModelLoader(fetcher, tmp_path, tenant_id=0)
    base = Path(loader.ensure_base_model_local("s3://bucket/base/", "ep1",
                                               base_digest="sha256:base"))
    lora = Path(loader.ensure_lora_local("s3://bucket/lora/", "ep1",
                                         base_digest="sha256:base",
                                         adapter_digest="sha256:lora"))
    old_ts = time.time() - 10 * 86400
    os.utime(base / ".last-used", (old_ts, old_ts))
    os.utime(lora / ".last-used", (old_ts, old_ts))

    gc = ModelCacheGC(loader.cache, max_bytes=10 ** 12,
                      base_ttl_days=30, adapter_ttl_days=7,
                      high_watermark=100, low_watermark=99)
    result = gc.run_once()

    assert base.exists()
    assert not lora.exists()
    assert result["entries"] == 1


def test_shared_cache_lease_protects_entry_from_gc(tmp_path: Path) -> None:
    fetcher = _FakeFetcher({"config.json": b"{}"})
    loader = ModelLoader(fetcher, tmp_path, tenant_id=0)
    entry = Path(loader.ensure_base_model_local("s3://bucket/base/leased/", "ep1"))
    old_ts = time.time() - 3 * 86400
    os.utime(entry / ".last-used", (old_ts, old_ts))

    loader.cache.acquire_lease(entry, "worker-1", task_id="t1", ttl_seconds=60)
    gc = ModelCacheGC(loader.cache, max_bytes=10 ** 12, base_ttl_days=1,
                      adapter_ttl_days=1, high_watermark=100, low_watermark=99)
    gc.run_once()
    assert entry.exists()

    loader.cache.release_lease(entry, "worker-1")
    gc.run_once()
    assert not entry.exists()


def test_lease_is_visible_to_other_worker_instance(tmp_path: Path) -> None:
    fetcher = _FakeFetcher({"config.json": b"{}"})
    owner = ModelLoader(fetcher, tmp_path, tenant_id=0)
    observer = ModelLoader(fetcher, tmp_path, tenant_id=0)
    entry = Path(owner.ensure_base_model_local("s3://bucket/base/cross/", "ep1"))
    old_ts = time.time() - 3 * 86400
    os.utime(entry / ".last-used", (old_ts, old_ts))
    owner.cache.acquire_lease(entry, "worker-1", ttl_seconds=60)

    gc = ModelCacheGC(observer.cache, max_bytes=10 ** 12, base_ttl_days=1,
                      adapter_ttl_days=1, high_watermark=100, low_watermark=99)
    gc.run_once()
    assert entry.exists()


def test_expired_cache_lease_does_not_block_gc(tmp_path: Path) -> None:
    fetcher = _FakeFetcher({"config.json": b"{}"})
    loader = ModelLoader(fetcher, tmp_path, tenant_id=0)
    entry = Path(loader.ensure_base_model_local("s3://bucket/base/expired/", "ep1"))
    old_ts = time.time() - 3 * 86400
    os.utime(entry / ".last-used", (old_ts, old_ts))

    loader.cache.acquire_lease(entry, "worker-1", ttl_seconds=0)
    gc = ModelCacheGC(loader.cache, max_bytes=10 ** 12, base_ttl_days=1,
                      adapter_ttl_days=1, high_watermark=100, low_watermark=99)
    gc.run_once()

    assert not entry.exists()
