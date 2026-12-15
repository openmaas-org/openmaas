# AI-MaaS - AI Model as a Service Platform
# Copyright (c) 2026 清如许 <solomonxu@163.com>
# SPDX-License-Identifier: Apache-2.0

"""推理模型共享缓存：稳定 key、原子下载、manifest 校验与本地锁。"""

from __future__ import annotations

import fcntl
import hashlib
import json
import logging
import os
import shutil
import time
import uuid
from contextlib import contextmanager
from pathlib import Path
from typing import Any, Iterator

from maas_runtime import model_cache_metrics

logger = logging.getLogger(__name__)

CACHE_VERSION = "v1"
COMPLETE_FILE = ".complete"
META_FILE = "_cache-meta.json"
LAST_USED_FILE = ".last-used"
LEASE_DIR = ".leases"
LEASE_TTL_SECONDS = 300


class ModelCache:
    """按模型 URI + manifest 摘要共享缓存 base/lora。"""

    def __init__(self, root: str | Path, fetcher: Any, tenant_id: int = 0) -> None:
        self._root = Path(root) / "cache" / CACHE_VERSION
        self._locks = self._root / ".locks"
        self._leases = self._root / LEASE_DIR
        self._fetcher = fetcher
        self._tenant_id = tenant_id

    @property
    def root(self) -> Path:
        """缓存根目录（GC 使用）。"""
        return self._root

    def ensure(self, uri: str, kind: str, *,
               base_digest: str | None = None,
               adapter_digest: str | None = None) -> Path:
        """确保资产已缓存并返回共享路径。

        - base：优先按不可变 base_digest 复用；
        - lora：按 base_digest + adapter_digest 绑定；
        - 缺 digest 时回退 URI + manifest（兼容旧 LLM 缓存）。
        """
        base_digest = _clean_digest(base_digest)
        adapter_digest = _clean_digest(adapter_digest)
        if adapter_digest and not base_digest:
            raise ValueError("adapter_digest requires base_digest")
        if kind == "base" and adapter_digest:
            raise ValueError("base cache cannot use adapter_digest")
        if kind == "lora" and base_digest and not adapter_digest:
            raise ValueError("lora base_digest requires adapter_digest")
        self._root.mkdir(parents=True, exist_ok=True)
        self._locks.mkdir(parents=True, exist_ok=True)
        self._leases.mkdir(parents=True, exist_ok=True)
        manifest = self._read_manifest(uri)
        manifest_sha = _sha256(manifest) if manifest is not None else ""
        key = self._key(uri, kind, manifest_sha, base_digest, adapter_digest)
        dest = self._root / kind / str(self._tenant_id) / key
        lock_path = self._locks / f"{kind}-{key}.lock"
        with _file_lock(lock_path):
            if self._is_complete(dest, uri, manifest_sha, base_digest, adapter_digest):
                model_cache_metrics.hit()
                self.touch(dest)
                logger.info("[MODEL CACHE] hit kind=%s key=%s uri=%s dest=%s",
                            kind, key, uri, dest)
                return dest
            tmp = dest.parent / f".tmp-{key}-{uuid.uuid4().hex}"
            try:
                model_cache_metrics.miss()
                logger.info("[MODEL CACHE] miss kind=%s key=%s uri=%s dest=%s",
                            kind, key, uri, dest)
                self._fetcher.download(uri, tmp)
                self._verify_sizes(tmp, manifest)
                self._write_meta(tmp, uri, kind, key, manifest_sha,
                                 base_digest, adapter_digest)
                (tmp / COMPLETE_FILE).write_text("ok\n", encoding="utf-8")
                self._replace(tmp, dest)
                self.touch(dest)
                return dest
            finally:
                if tmp.exists():
                    shutil.rmtree(tmp, ignore_errors=True)

    def acquire_lease(self, path: str | Path, owner: str, *,
                      task_id: str | None = None,
                      ttl_seconds: int = LEASE_TTL_SECONDS) -> Path:
        """写入共享卷 lease，供其他 worker 的 GC 保护活跃缓存。"""
        target = Path(path)
        meta = _read_json(target / META_FILE) or {}
        kind = str(meta.get("kind") or "")
        key = str(meta.get("key") or target.name)
        if not kind or not key:
            raise ValueError(f"cache entry missing metadata: {target}")
        self._leases.mkdir(parents=True, exist_ok=True)
        lease = self._lease_path(kind, key, owner)
        ttl = max(0, int(ttl_seconds))
        payload = {
            "kind": kind,
            "key": key,
            "owner": owner,
            "taskId": task_id,
            "expiresAt": time.time() + ttl,
            "updatedAt": time.time(),
        }
        tmp = lease.with_name(f".tmp-{lease.name}-{uuid.uuid4().hex}")
        tmp.write_text(json.dumps(payload, ensure_ascii=False, sort_keys=True),
                       encoding="utf-8")
        os.replace(tmp, lease)
        logger.info("[MODEL CACHE LEASE] acquired kind=%s key=%s owner=%s task=%s",
                    kind, key, owner, task_id)
        return lease

    def renew_lease(self, path: str | Path, owner: str, *,
                    task_id: str | None = None,
                    ttl_seconds: int = LEASE_TTL_SECONDS) -> Path:
        """续租（lease 不存在时重建）。"""
        return self.acquire_lease(path, owner, task_id=task_id, ttl_seconds=ttl_seconds)

    def release_lease(self, path: str | Path, owner: str) -> None:
        """释放当前 owner 的 lease。"""
        target = Path(path)
        meta = _read_json(target / META_FILE) or {}
        kind = str(meta.get("kind") or "")
        key = str(meta.get("key") or target.name)
        if not kind or not key:
            return
        lease = self._lease_path(kind, key, owner)
        try:
            lease.unlink(missing_ok=True)
            logger.info("[MODEL CACHE LEASE] released kind=%s key=%s owner=%s",
                        kind, key, owner)
        except OSError:
            pass

    def has_active_lease(self, path: str | Path, now: float | None = None) -> bool:
        """是否存在未过期的任意 owner lease。"""
        target = Path(path)
        meta = _read_json(target / META_FILE) or {}
        kind = str(meta.get("kind") or "")
        key = str(meta.get("key") or target.name)
        if not kind or not key or not self._leases.is_dir():
            return False
        current = time.time() if now is None else now
        active = False
        for lease in self._leases.glob(f"{kind}-{key}--*.json"):
            data = _read_json(lease) or {}
            try:
                expires = float(data.get("expiresAt") or 0)
            except (TypeError, ValueError):
                expires = 0
            if expires > current:
                active = True
            else:
                try:
                    lease.unlink(missing_ok=True)
                except OSError:
                    pass
        return active

    def _lease_path(self, kind: str, key: str, owner: str) -> Path:
        owner_key = hashlib.sha256(owner.encode("utf-8")).hexdigest()[:16]
        return self._leases / f"{kind}-{key}--{owner_key}.json"

    def link_view(self, path: str | Path, dest: str | Path) -> Path:
        """把缓存内容（排除元数据）硬链接成引擎可直接读取的目录。"""
        source = Path(path)
        target = Path(dest)
        shutil.rmtree(target, ignore_errors=True)
        target.parent.mkdir(parents=True, exist_ok=True)

        def ignore(_path: str, names: list[str]) -> set[str]:
            return {name for name in names
                    if name in (COMPLETE_FILE, META_FILE, LAST_USED_FILE)}

        def link_or_copy(src: str, dst: str) -> str:
            try:
                os.link(src, dst)
            except OSError:
                shutil.copy2(src, dst)
            return dst

        shutil.copytree(source, target, ignore=ignore, copy_function=link_or_copy)
        return target

    def touch(self, path: str | Path) -> None:
        """更新最近使用时间，供 LRU/GC 使用。"""
        target = Path(path) / LAST_USED_FILE
        try:
            target.touch(exist_ok=True)
            os.utime(target, None)
        except OSError:
            pass

    def entries(self) -> list[dict[str, Any]]:
        """列出缓存的 base/lora 条目。"""
        result: list[dict[str, Any]] = []
        if not self._root.is_dir():
            return result
        for kind in ("base", "lora", "nsfw"):
            base = self._root / kind
            if not base.is_dir():
                continue
            for tenant in base.iterdir():
                if not tenant.is_dir():
                    continue
                for entry in tenant.iterdir():
                    if not entry.is_dir() or entry.name.startswith(".tmp-"):
                        continue
                    meta = _read_json(entry / META_FILE) or {}
                    last_used = _mtime(entry / LAST_USED_FILE, entry)
                    result.append({
                        "path": entry,
                        "kind": kind,
                        "key": entry.name,
                        "meta": meta,
                        "sizeBytes": int(meta.get("sizeBytes") or _dir_size(entry)),
                        "lastUsed": last_used,
                    })
        model_cache_metrics.set_usage(
            len(result), sum(int(item["sizeBytes"]) for item in result))
        return result

    def delete(self, path: str | Path) -> int:
        """删除缓存条目并清理空父目录；返回释放字节数。"""
        target = Path(path)
        root = self._root.resolve()
        if root not in target.resolve().parents:
            raise ValueError(f"refuse to delete outside cache: {target}")
        size = _dir_size(target)
        meta = _read_json(target / META_FILE) or {}
        shutil.rmtree(target, ignore_errors=True)
        model_cache_metrics.evicted()
        if meta.get("kind") and meta.get("key"):
            for lease in self._leases.glob(f"{meta['kind']}-{meta['key']}--*.json"):
                lease.unlink(missing_ok=True)
        _prune_empty(target.parent, self._root)
        return size

    def has_lock(self, kind: str, key: str) -> bool:
        """判断条目是否仍在下载/使用（锁文件存在且被占用）。"""
        lock = self._locks / f"{kind}-{key}.lock"
        if not lock.exists():
            return False
        try:
            with lock.open("a+") as handle:
                fcntl.flock(handle, fcntl.LOCK_EX | fcntl.LOCK_NB)
                fcntl.flock(handle, fcntl.LOCK_UN)
                return False
        except OSError:
            return True

    def _read_manifest(self, uri: str) -> bytes | None:
        reader = getattr(self._fetcher, "read_bytes", None)
        if reader is None:
            return None
        try:
            data = reader(uri, "_manifest.json")
        except Exception as exc:  # noqa: BLE001 - 旧制品可能没有 manifest
            logger.debug("[MODEL CACHE] manifest unavailable uri=%s error=%s", uri, exc)
            return None
        return data or None

    @staticmethod
    def _key(uri: str, kind: str, manifest_sha: str,
             base_digest: str | None = None,
             adapter_digest: str | None = None) -> str:
        if kind in ("base", "nsfw") and base_digest:
            seed = f"{kind}|{base_digest}"
        elif kind == "lora" and base_digest and adapter_digest:
            seed = f"lora|{base_digest}|{adapter_digest}"
        else:
            normalized = uri.rstrip("/") + "/"
            seed = f"{kind}|{normalized}|{manifest_sha}"
        return hashlib.sha256(seed.encode("utf-8")).hexdigest()[:32]

    def _is_complete(self, dest: Path, uri: str, manifest_sha: str,
                     base_digest: str | None = None,
                     adapter_digest: str | None = None) -> bool:
        if not (dest / COMPLETE_FILE).exists():
            return False
        meta = _read_json(dest / META_FILE) or {}
        if base_digest:
            if meta.get("baseDigest") != base_digest:
                return False
            if adapter_digest and meta.get("adapterDigest") != adapter_digest:
                return False
            return True
        return (meta.get("sourceUri") == uri
                and meta.get("manifestSha256") == manifest_sha)

    def _write_meta(self, tmp: Path, uri: str, kind: str, key: str,
                    manifest_sha: str, base_digest: str | None,
                    adapter_digest: str | None) -> None:
        meta = {
            "sourceUri": uri,
            "kind": kind,
            "key": key,
            "manifestSha256": manifest_sha,
            "baseDigest": base_digest,
            "adapterDigest": adapter_digest,
            "sizeBytes": _dir_size(tmp),
            "createdAt": time.time(),
        }
        (tmp / META_FILE).write_text(
            json.dumps(meta, ensure_ascii=False, sort_keys=True), encoding="utf-8")

    @staticmethod
    def _verify_sizes(tmp: Path, manifest: bytes | None) -> None:
        if not manifest:
            return
        try:
            data = json.loads(manifest.decode("utf-8"))
        except (UnicodeDecodeError, ValueError):
            return
        for entry in data.get("files") or []:
            name = entry.get("path")
            expected = entry.get("size")
            if not name or expected is None:
                continue
            local = tmp / name
            if not local.is_file() or local.stat().st_size != int(expected):
                raise ValueError(f"cache checksum/size mismatch: {name}")

    @staticmethod
    def _replace(tmp: Path, dest: Path) -> None:
        dest.parent.mkdir(parents=True, exist_ok=True)
        if dest.exists():
            shutil.rmtree(dest, ignore_errors=True)
        tmp.rename(dest)


@contextmanager
def _file_lock(path: Path) -> Iterator[None]:
    path.parent.mkdir(parents=True, exist_ok=True)
    with path.open("a+") as handle:
        fcntl.flock(handle, fcntl.LOCK_EX)
        try:
            yield
        finally:
            fcntl.flock(handle, fcntl.LOCK_UN)


def _sha256(data: bytes) -> str:
    return hashlib.sha256(data).hexdigest()


def _clean_digest(value: str | None) -> str | None:
    return value.strip() if value is not None and value.strip() else None


def _read_json(path: Path) -> dict[str, Any] | None:
    try:
        return json.loads(path.read_text(encoding="utf-8"))
    except (OSError, ValueError):
        return None


def _mtime(path: Path, fallback: Path) -> float:
    try:
        return path.stat().st_mtime
    except OSError:
        try:
            return fallback.stat().st_mtime
        except OSError:
            return 0.0


def _dir_size(path: Path) -> int:
    total = 0
    for entry in path.rglob("*"):
        if entry.is_file():
            try:
                total += entry.stat().st_size
            except OSError:
                pass
    return total


def _prune_empty(path: Path, root: Path) -> None:
    current = path
    while current != root and root in current.parents:
        try:
            current.rmdir()
        except OSError:
            return
        current = current.parent
