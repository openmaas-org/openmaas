# AI-MaaS - AI Model as a Service Platform
# Copyright (c) 2026 清如许 <solomonxu@163.com>
# SPDX-License-Identifier: Apache-2.0

"""ModelScope 模型源：列文件 + 下载（懒导入 modelscope）。

说明：
- 未安装 modelscope 时抛出 ``SourceUnavailable("modelscope not installed")``；
- 文件下载走 modelscope 官方 ``model_file_download``（自带鉴权与本地缓存），
  再把缓存文件按 offset 写入目标，保持与 HF 相同的 ``ModelSource`` 契约；
- 异常统一映射为 RepoNotFound / AuthFailed / NetworkError / ChecksumError。
"""

from __future__ import annotations

import asyncio
import hashlib
import os
from pathlib import Path
from typing import Any

from model_puller.pullers.base import (
    AuthFailed,
    ChecksumError,
    ChunkCallback,
    HubError,
    ModelSource,
    NetworkError,
    RemoteFile,
    RepoNotFound,
    SourceUnavailable,
    apply_patterns,
)

DEFAULT_REVISION = "master"


class ModelScopeSource(ModelSource):
    """ModelScope 数据源。"""

    def __init__(self, endpoint: str | None, token: str | None, cache_dir: str | None,
                 offline: bool, chunk_size: int) -> None:
        self._endpoint = endpoint
        self._token = token or None
        self._cache = cache_dir or None
        self._offline = offline
        self._chunk_size = max(1024, chunk_size)

    # ---------- ModelSource 契约 ----------
    async def resolve_revision(self, repo_id: str, revision: str | None) -> str:
        return self._normalize_revision(revision)

    async def list_files(self, repo_id: str, revision: str | None,
                         patterns: list[str] | None = None,
                         exclude_patterns: list[str] | None = None) -> list[RemoteFile]:
        try:
            files = await asyncio.to_thread(self._list_sync, repo_id, revision)
        except HubError:
            raise
        return apply_patterns(files, patterns, exclude_patterns)

    async def download_file(self, repo_id: str, revision: str | None, remote: RemoteFile,
                            dest: Path, offset: int, on_chunk: ChunkCallback) -> int:
        if remote.size and offset == remote.size:      # 已完整：跳过（待校验/上传）
            return offset
        if remote.size and offset > remote.size:        # 陈旧分片：丢弃重来
            dest.unlink(missing_ok=True)
            offset = 0
        cached = await asyncio.to_thread(self._fetch, repo_id, revision, remote.path)
        return await self._copy_from_cache(cached, dest, offset, remote, on_chunk)

    # ---------- 内部实现 ----------
    @staticmethod
    def _normalize_revision(revision: str | None) -> str:
        """把平台默认占位版本（空 / main / HEAD）归一到 ModelScope 默认分支。

        ModelScope 默认分支为 master，而后端/前端默认下发 ``main``，
        直接透传会得到 404（仓库目录树不存在）。
        """
        if not revision or not revision.strip():
            return DEFAULT_REVISION
        if revision.strip().lower() in ("main", "head"):
            return DEFAULT_REVISION
        return revision.strip()

    def _list_sync(self, repo_id: str, revision: str | None) -> list[RemoteFile]:
        api_cls = self._import()[0]
        try:
            api = api_cls()
            raw = api.get_model_files(model_id=repo_id, revision=self._normalize_revision(revision),
                                      recursive=True)
        except Exception as ex:  # noqa: BLE001 - 统一映射平台无关错误
            self._raise(ex)
        result: list[RemoteFile] = []
        for item in raw or []:
            path, size, sha, kind = self._field(item)
            if not path or (kind or "").upper() == "TREE":
                continue
            result.append(RemoteFile(path=path, size=int(size or 0), sha256=sha,
                                     is_lfs=bool(sha)))
        return result

    def _fetch(self, repo_id: str, revision: str, file_path: str) -> str:
        downloader = self._import()[1]
        kwargs: dict[str, Any] = {"model_id": repo_id, "file_path": file_path,
                                  "revision": self._normalize_revision(revision)}
        if self._cache:
            kwargs["cache_dir"] = self._cache
        if self._token:
            kwargs["token"] = self._token
        try:
            return downloader(**kwargs)
        except TypeError:
            # 兼容旧版签名（位置参数 model_id/file_path）
            return downloader(repo_id, file_path, revision=kwargs["revision"])
        except Exception as ex:  # noqa: BLE001
            self._raise(ex)
        raise NetworkError("modelscope download failed")  # pragma: no cover

    async def _copy_from_cache(self, cached: str, dest: Path, offset: int, remote: RemoteFile,
                               on_chunk: ChunkCallback) -> int:
        dest.parent.mkdir(parents=True, exist_ok=True)
        digest = hashlib.sha256() if offset == 0 else None
        written = offset
        mode = "r+b" if offset > 0 and dest.exists() else "wb"
        with open(cached, "rb") as source, open(dest, mode) as target:
            if offset > 0:
                target.seek(offset)
            source.seek(offset if offset > 0 and dest.exists() else 0)
            while True:
                chunk = source.read(self._chunk_size)
                if not chunk:
                    break
                target.write(chunk)
                written += len(chunk)
                if digest is not None:
                    digest.update(chunk)
                await on_chunk(len(chunk))
                if remote.size and written >= remote.size:
                    break
        if digest is not None and remote.sha256:
            if digest.hexdigest().lower() != remote.sha256.lower():
                raise ChecksumError(f"checksum mismatch: {remote.path}")
        return written

    def _import(self) -> tuple[Any, Any]:
        """懒导入 modelscope；未安装时抛出明确错误。"""
        self._prepare_env()
        try:
            from modelscope.hub.api import HubApi  # noqa: PLC0415
            from modelscope.hub.file_download import model_file_download  # noqa: PLC0415

            return HubApi, model_file_download
        except Exception as ex:  # noqa: BLE001 - 未安装或导入失败
            raise SourceUnavailable("modelscope not installed") from ex

    def _prepare_env(self) -> None:
        if self._endpoint:
            os.environ.setdefault("MODELSCOPE_ENDPOINT", self._endpoint)
        if self._cache:
            os.environ.setdefault("MODELSCOPE_CACHE", self._cache)
        if self._offline:
            os.environ.setdefault("MODELSCOPE_OFFLINE", "1")

    @staticmethod
    def _field(item: Any) -> tuple[str | None, int, str | None, str | None]:
        """兼容 dict / 对象两种返回结构。"""
        def get(*names: str) -> Any:
            for name in names:
                if isinstance(item, dict) and item.get(name) is not None:
                    return item.get(name)
                if not isinstance(item, dict) and getattr(item, name, None) is not None:
                    return getattr(item, name)
            return None

        path = get("Path", "path")
        size = get("Size", "size") or 0
        sha = get("Sha256", "sha256", "Revision")
        kind = get("Type", "type")
        return (str(path) if path else None, int(size), (str(sha) if sha else None),
                (str(kind) if kind else None))

    @staticmethod
    def _raise(ex: Exception) -> None:
        """异常 → 平台无关错误。"""
        message = str(ex)
        lowered = message.lower()
        if "401" in lowered or "403" in lowered or "auth" in lowered or "token" in lowered \
                or "unauthorized" in lowered:
            raise AuthFailed(message) from ex
        if "404" in lowered or "not found" in lowered or "notexist" in lowered \
                or "does not exist" in lowered:
            raise RepoNotFound(message) from ex
        raise NetworkError(message) from ex
