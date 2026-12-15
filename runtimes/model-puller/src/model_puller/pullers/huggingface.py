# AI-MaaS - AI Model as a Service Platform
# Copyright (c) 2026 清如许 <solomonxu@163.com>
# SPDX-License-Identifier: Apache-2.0

"""HuggingFace 模型源：列文件 + HTTP Range 流式下载。"""

from __future__ import annotations

import asyncio
import hashlib
import logging
from pathlib import Path

from model_puller.pullers.base import (
    AuthFailed,
    ChunkCallback,
    ModelSource,
    RemoteFile,
    apply_patterns,
)

logger = logging.getLogger(__name__)


class _RangeNotSatisfiable(Exception):
    """服务端 416：本地偏移无效，需从头下载。"""


class _RangeMismatch(Exception):
    """服务端 206 的 Content-Range 起始与请求偏移不一致：分片不可信，需从头下载。"""


class _AuthFailure(Exception):
    """源站返回 401/403：需区分 Token/许可问题并避免无意义重试。"""

    def __init__(self, status_code: int, url: str) -> None:
        super().__init__(f"HTTP {status_code} for {url}")
        self.status_code = status_code
        self.url = url


def _range_starts_at(content_range: str, offset: int) -> bool:
    """解析 `Content-Range: bytes start-end/total`，判断 start 是否等于 offset（无法解析时视为通过）。"""
    try:
        spec = content_range.split(" ", 1)[-1].split("/", 1)[0]
        start = int(spec.split("-", 1)[0])
        return start == offset
    except (ValueError, IndexError):
        return True


def _lfs_sha256(lfs: object) -> str | None:
    """兼容 huggingface_hub 字段差异：旧版为 oid，2.x 为 sha256。"""
    if lfs is None:
        return None
    return getattr(lfs, "oid", None) or getattr(lfs, "sha256", None)


class HuggingFaceSource(ModelSource):
    """M0 唯一数据源；镜像地址由构造参数 endpoint 决定。"""

    def __init__(self, endpoint: str, token: str | None, chunk_size: int, max_retries: int,
                 backoff_base: float, connect_timeout: float, read_timeout: float,
                 official_endpoint: str = "https://huggingface.co") -> None:
        import httpx  # 延迟导入，避免无依赖环境（如单测）导入失败

        self._endpoint = endpoint.rstrip("/")
        self._official_endpoint = (official_endpoint or "https://huggingface.co").rstrip("/")
        self._token = token
        self._chunk_size = chunk_size
        self._max_retries = max_retries
        self._backoff = backoff_base
        headers = {"Authorization": f"Bearer {token}"} if token else {}
        self._client = httpx.AsyncClient(
            follow_redirects=True, headers=headers,
            timeout=httpx.Timeout(read_timeout, connect=connect_timeout))

    def _download_endpoints(self) -> list[str]:
        """下载端点顺序：镜像 403 时同源回退官方（不跨 HF/ModelScope）。"""
        endpoints = [self._endpoint]
        if "hf-mirror.com" in self._endpoint \
                and self._official_endpoint != self._endpoint:
            endpoints.append(self._official_endpoint)
        return endpoints

    def _auth_failed(self, failure: _AuthFailure) -> AuthFailed:
        """把 401/403 转成可操作错误，避免前端只看到裸 403。"""
        return AuthFailed(
            f"HTTP {failure.status_code} for {failure.url}; "
            "模型可能为 gated/private，或 Token 缺失/无效/未接受 license。"
            "请在设置中配置有读取权限的 Token，并在模型页接受许可；"
            f"gated 模型建议使用官方 endpoint {self._official_endpoint}。")

    async def resolve_revision(self, repo_id: str, revision: str | None) -> str:
        # M0 直接沿用请求版本；精确 commit 解析留待 M1
        return revision or "main"

    async def list_files(self, repo_id: str, revision: str | None,
                         patterns: list[str] | None = None,
                         exclude_patterns: list[str] | None = None) -> list[RemoteFile]:
        attempts = max(1, self._max_retries)
        last: Exception | None = None
        for attempt in range(1, attempts + 1):
            try:
                files = await asyncio.to_thread(self._list_sync, repo_id, revision)
                if files:
                    return apply_patterns(files, patterns, exclude_patterns)
                last = RuntimeError("empty file list from huggingface_hub")
            except Exception as ex:  # noqa: BLE001 - 网络/解析异常统一重试
                last = ex
            if attempt < attempts:
                await asyncio.sleep(self._backoff * 2 ** (attempt - 1))
        # 兜底 1：HTTP tree API（分页）
        try:
            files = await self._list_http(repo_id, revision)
            if files:
                return apply_patterns(files, patterns, exclude_patterns)
        except Exception as ex:  # noqa: BLE001
            last = ex
        # 兜底 2：模型元信息 siblings（单次请求，超大仓库最稳）
        try:
            files = await self._list_model_info(repo_id, revision)
            if files:
                return apply_patterns(files, patterns, exclude_patterns)
        except Exception as ex:  # noqa: BLE001
            last = ex
        raise RuntimeError(f"list files failed for {repo_id}@{revision or 'main'}: {last}")

    async def _list_model_info(self, repo_id: str, revision: str | None) -> list[RemoteFile]:
        """通过 /api/models?blobs=true 读取 siblings（含 size），单次请求，适合超大仓库。"""
        rev = revision or "main"
        url = f"{self._endpoint}/api/models/{repo_id}?blobs=true&revision={rev}"
        result: list[RemoteFile] = []
        last: Exception | None = None
        for attempt in range(1, max(1, self._max_retries) + 1):
            try:
                response = await self._client.get(url, headers={"Accept": "application/json"})
                if response.status_code >= 400:
                    raise RuntimeError(f"model info HTTP {response.status_code}")
                doc = response.json()
                for sib in doc.get("siblings") or []:
                    path = sib.get("rfilename")
                    size = sib.get("size")
                    if not path or size is None:
                        continue
                    lfs = sib.get("lfs") or {}
                    result.append(RemoteFile(path=path, size=int(size),
                                             sha256=lfs.get("oid") or lfs.get("sha256"),
                                             is_lfs=bool(lfs)))
                return result
            except Exception as ex:  # noqa: BLE001
                last = ex
                if attempt < max(1, self._max_retries):
                    await asyncio.sleep(self._backoff * 2 ** (attempt - 1))
        raise RuntimeError(str(last))

    async def _list_http(self, repo_id: str, revision: str | None) -> list[RemoteFile]:
        """通过 HF 兼容的 tree API 列文件（分页跟随 Link），解析 size/lfs；带重试。"""
        last: Exception | None = None
        for attempt in range(1, max(1, self._max_retries) + 1):
            try:
                return await self._list_http_once(repo_id, revision)
            except Exception as ex:  # noqa: BLE001
                last = ex
                if attempt < max(1, self._max_retries):
                    await asyncio.sleep(self._backoff * 2 ** (attempt - 1))
        raise RuntimeError(str(last))

    async def _list_http_once(self, repo_id: str, revision: str | None) -> list[RemoteFile]:
        rev = revision or "main"
        url = f"{self._endpoint}/api/models/{repo_id}/tree/{rev}?recursive=true"
        result: list[RemoteFile] = []
        for _ in range(200):  # 分页上限，防御死循环
            response = await self._client.get(url, headers={"Accept": "application/json"})
            if response.status_code >= 400:
                raise RuntimeError(f"tree api HTTP {response.status_code}")
            try:
                entries = response.json()
            except Exception as ex:  # noqa: BLE001 - 空/非 JSON 响应
                raise RuntimeError(f"tree api invalid json: {ex}") from ex
            for entry in entries:
                if entry.get("type") != "file":
                    continue
                size = entry.get("size")
                if size is None:
                    continue
                lfs = entry.get("lfs") or {}
                result.append(RemoteFile(path=entry.get("path"), size=int(size),
                                         sha256=lfs.get("oid") or lfs.get("sha256"),
                                         is_lfs=bool(lfs)))
            link = response.headers.get("link")
            nxt = None
            if link and 'rel="next"' in link:
                nxt = link.split(";")[0].strip().strip("<>")
            if not nxt:
                break
            url = nxt
        return result

    def _list_sync(self, repo_id: str, revision: str | None) -> list[RemoteFile]:
        from huggingface_hub import HfApi

        api = HfApi(endpoint=self._endpoint, token=self._token)
        result: list[RemoteFile] = []
        for entry in api.list_repo_tree(repo_id=repo_id, revision=revision, recursive=True):
            size = getattr(entry, "size", None)
            if size is None:              # 目录项无 size
                continue
            lfs = getattr(entry, "lfs", None)
            result.append(RemoteFile(path=entry.path, size=int(size),
                                     sha256=_lfs_sha256(lfs), is_lfs=bool(lfs)))
        return result

    async def download_file(self, repo_id: str, revision: str | None, remote: RemoteFile,
                            dest: Path, offset: int, on_chunk: ChunkCallback) -> int:
        resolve_path = f"{repo_id}/resolve/{revision or 'main'}/{remote.path}"
        # 已完整下载（待校验/上传）：跳过重复下载，避免服务端未干净关闭导致超时→全量重下
        if remote.size and offset == remote.size:
            return offset
        # 防御损坏/超长分片：偏移超过远端大小时不可信，丢弃重来
        if remote.size and offset > remote.size:
            dest.unlink(missing_ok=True)
            offset = 0
        attempts = max(1, self._max_retries)
        endpoints = self._download_endpoints()
        for endpoint_index, endpoint in enumerate(endpoints):
            for attempt in range(1, attempts + 1):
                # 每次尝试重新解析（Xet/CDN 签名链接一次性或短时效）
                url = f"{endpoint}/{resolve_path}"
                try:
                    return await self._stream_once(url, dest, offset, on_chunk, remote.size)
                except _RangeNotSatisfiable:
                    # 416：本地分片与远端不一致 → 丢弃并从头下载（不计入退避失败）
                    dest.unlink(missing_ok=True)
                    offset = 0
                    continue
                except _RangeMismatch:
                    # 206 起始偏移不符（镜像/一次性链接）：分片不可信 → 丢弃从头下载
                    dest.unlink(missing_ok=True)
                    offset = 0
                    continue
                except _AuthFailure as ex:
                    # 401/403 不重试；镜像站对 gated 文件常见该错误，同源切官方一次
                    if endpoint_index + 1 < len(endpoints):
                        logger.warning(
                            "[PULLER HF AUTH FALLBACK] repoId=%s path=%s status=%s "
                            "from=%s to=%s",
                            repo_id, remote.path, ex.status_code, endpoint,
                            endpoints[endpoint_index + 1])
                        break
                    raise self._auth_failed(ex) from ex
                except Exception:  # noqa: BLE001 - 网络类异常统一重试（含 416 无 Range 情形）
                    if attempt >= attempts:
                        raise
                    await asyncio.sleep(self._backoff * 2 ** (attempt - 1))
        raise RuntimeError("unreachable")

    async def _stream_once(self, url: str, dest: Path, offset: int,
                           on_chunk: ChunkCallback, size: int | None = None) -> int:
        headers = {"Range": f"bytes={offset}-"} if offset else {}
        async with self._client.stream("GET", url, headers=headers) as response:
            if response.status_code == 416 and offset:
                raise _RangeNotSatisfiable()
            if response.status_code in (401, 403):
                raise _AuthFailure(response.status_code, url)
            if response.status_code not in (200, 206):
                response.raise_for_status()
            # 206 续传：校验 Content-Range 起始偏移与请求一致，否则分片不可信
            if offset and response.status_code == 206:
                content_range = response.headers.get("content-range")
                if content_range and not _range_starts_at(content_range, offset):
                    raise _RangeMismatch()
            # 服务端忽略 Range 返回 200 → 从头覆盖写，避免与已有分片拼接重复
            if response.status_code == 200 and offset:
                mode = "wb"
                written = 0
            else:
                mode = "ab" if offset else "wb"
                written = offset
            dest.parent.mkdir(parents=True, exist_ok=True)
            with open(dest, mode) as handle:
                async for chunk in response.aiter_bytes(chunk_size=self._chunk_size):
                    if not chunk:                      # 服务端空 chunk（保活）：忽略
                        continue
                    handle.write(chunk)
                    written += len(chunk)
                    await on_chunk(len(chunk))
                    # 已收满已知大小：主动结束，不依赖服务端关闭连接（hf-mirror/CDN 常见不干净关闭）
                    if size and written >= size:
                        break
            return written

    async def stream_parts(self, repo_id: str, revision: str | None, remote: RemoteFile,
                           start_offset: int, part_size: int, on_part) -> tuple[int, str | None]:
        """流式直传：按 ``part_size`` 切块回调 ``on_part(part_number, data)``，不落本地盘。

        仅当 ``start_offset==0`` 时返回整文件 sha256（供校验）；续传时为 ``None``。
        服务端忽略 Range（返回 200）但请求了偏移 → 抛 ``_RangeMismatch``（由调用方重建分片）。
        镜像 401/403 时同源回退官方 endpoint 一次。
        """
        endpoints = self._download_endpoints()
        for index, endpoint in enumerate(endpoints):
            try:
                return await self._stream_parts_once(
                    endpoint, repo_id, revision, remote, start_offset, part_size, on_part)
            except _AuthFailure as ex:
                if index + 1 < len(endpoints):
                    logger.warning(
                        "[PULLER HF AUTH FALLBACK] repoId=%s path=%s status=%s from=%s to=%s",
                        repo_id, remote.path, ex.status_code, endpoint, endpoints[index + 1])
                    continue
                raise self._auth_failed(ex) from ex
        raise RuntimeError("unreachable")

    async def _stream_parts_once(self, endpoint: str, repo_id: str, revision: str | None,
                                 remote: RemoteFile, start_offset: int, part_size: int,
                                 on_part) -> tuple[int, str | None]:
        """在指定 endpoint 上执行一次流式分片读取。"""
        resolve_path = f"{repo_id}/resolve/{revision or 'main'}/{remote.path}"
        url = f"{endpoint}/{resolve_path}"
        headers = {"Range": f"bytes={start_offset}-"} if start_offset else {}
        async with self._client.stream("GET", url, headers=headers) as response:
            if response.status_code == 416 and start_offset:
                raise _RangeNotSatisfiable()
            if response.status_code in (401, 403):
                raise _AuthFailure(response.status_code, url)
            if response.status_code not in (200, 206):
                response.raise_for_status()
            if start_offset and response.status_code == 206:
                content_range = response.headers.get("content-range")
                if content_range and not _range_starts_at(content_range, start_offset):
                    raise _RangeMismatch()
            if start_offset and response.status_code == 200:
                # 服务端忽略 Range：分片不可信，需从头重建
                raise _RangeMismatch()
            size = remote.size
            digest = hashlib.sha256() if start_offset == 0 else None
            written = start_offset
            part_number = start_offset // part_size + 1
            buf = bytearray()
            async for chunk in response.aiter_bytes(chunk_size=self._chunk_size):
                if not chunk:
                    continue
                buf += chunk
                while len(buf) >= part_size:
                    data = bytes(buf[:part_size])
                    del buf[:part_size]
                    if digest is not None:
                        digest.update(data)
                    await on_part(part_number, data)
                    part_number += 1
                    written += len(data)
                if size and written + len(buf) >= size:
                    break
            if buf:
                data = bytes(buf[: (size - written) if size else len(buf)])
                if digest is not None:
                    digest.update(data)
                await on_part(part_number, data)
                written += len(data)
            return written, (digest.hexdigest() if digest is not None else None)
