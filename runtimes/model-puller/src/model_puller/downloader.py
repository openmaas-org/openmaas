# AI-MaaS - AI Model as a Service Platform
# Copyright (c) 2026 清如许 <solomonxu@163.com>
# SPDX-License-Identifier: Apache-2.0

"""并行下载器：文件级跳过 + 字节级续传 + sha256 校验 + 失败快速取消。"""

from __future__ import annotations

import asyncio
import contextlib
import hashlib
import logging
import time
from pathlib import Path

from maas_runtime.errors import RuntimeTaskError
from maas_runtime.protocol import ErrorCode
from model_puller.manifest import ManifestEntry
from maas_runtime.progress import ProgressReporter
from maas_runtime.util import clamp_percent
from model_puller.pullers.base import ModelSource, RemoteFile
from model_puller.pullers.huggingface import _RangeMismatch, _RangeNotSatisfiable
from model_puller.resume import ResumeManager
from model_puller.uploader import MinioUploader

logger = logging.getLogger(__name__)

_PROGRESS_LOG_INTERVAL_S = 1.0   # 单文件进度日志节流，避免刷屏
_ACTIVITY_INTERVAL_S = 15.0      # 校验/上传阶段保活上报间隔（无字节增量时刷新活动时间与阶段）


@contextlib.asynccontextmanager
async def _activity(progress: ProgressReporter, interval_s: float = _ACTIVITY_INTERVAL_S):
    """校验/上传等无字节增量阶段：周期性强制上报，保持后端活动时间新鲜、UI 不死在 99%。"""
    async def tick() -> None:
        try:
            while True:
                await asyncio.sleep(interval_s)
                await progress.flush(force=True)
        except asyncio.CancelledError:
            pass

    task = asyncio.create_task(tick())
    try:
        yield
    finally:
        task.cancel()
        with contextlib.suppress(asyncio.CancelledError):
            await task


class ParallelDownloader:
    """并发下载多个文件并上传 MinIO。"""

    def __init__(self, source: ModelSource, uploader: MinioUploader, resume: ResumeManager,
                 progress: ProgressReporter, max_parallel: int, cancel_event: asyncio.Event,
                 stream_upload: bool = False, stream_part_size: int = 64 * 1024 * 1024) -> None:
        self._source = source
        self._uploader = uploader
        self._resume = resume
        self._stream_upload = stream_upload
        self._stream_part_size = max(stream_part_size, 5 * 1024 * 1024)
        self._progress = progress
        self._sem = asyncio.Semaphore(max(1, max_parallel))
        self._cancel = cancel_event

    async def run(self, repo_id: str, revision: str | None, target_uri: str,
                  object_prefix: str, files: list[RemoteFile]) -> list[ManifestEntry]:
        """并行下载全部文件；任一失败则取消其余任务并抛出。"""
        total = len(files)
        tasks = [asyncio.create_task(
                    self._one(repo_id, revision, target_uri, object_prefix, f, i + 1, total))
                 for i, f in enumerate(files)]
        try:
            return await asyncio.gather(*tasks)
        except BaseException:
            for task in tasks:
                task.cancel()
            raise

    async def _one(self, repo_id: str, revision: str | None, target_uri: str,
                   object_prefix: str, remote: RemoteFile,
                   index: int, total: int) -> ManifestEntry:
        async with self._sem:
            self._check_cancel()
            task_id = getattr(self._progress, "task_id", "-")
            object_key = object_prefix + remote.path
            # 1) 文件级续传：MinIO 已有同大小对象 → 跳过
            if await asyncio.to_thread(self._uploader.exists_with_size, object_key, remote.size):
                logger.info(
                    "[PULLER FILE SKIP] taskId=%s fileIndex=%s/%s path=%s size=%s reason=already_uploaded",
                    task_id, index, total, remote.path, remote.size)
                # 已存在文件由 handler 预扫描计入初始已下载（此处避免重复计数）
                return ManifestEntry(remote.path, remote.size, remote.sha256, object_key)
            # 流式直传（不落本地盘）：大 LFS 文件且源支持分块直传
            if (self._stream_upload and remote.is_lfs and remote.size >= self._stream_part_size
                    and hasattr(self._source, "stream_parts")):
                return await self._stream_one(repo_id, revision, target_uri, object_prefix,
                                              remote, index, total, object_key)
            # 2) 字节级续传：本地 .part 偏移
            part = self._resume.part_path(target_uri, remote.path)
            offset = self._resume.offset(part)
            # 陈旧/异常 .part：偏移超过文件大小 → 丢弃重下（避免累计越界/重复下载）
            if remote.size and offset > remote.size:
                logger.warning(
                    "[PULLER RESUME RESET] taskId=%s path=%s offset=%s size=%s reason=stale_part",
                    task_id, remote.path, offset, remote.size)
                part.unlink(missing_ok=True)
                offset = 0
            # 续传偏移由 handler 预扫描计入初始已下载（此处避免重复计数）
            logger.info(
                "[PULLER DOWNLOAD START] taskId=%s fileIndex=%s/%s path=%s size=%s resumedOffset=%s",
                task_id, index, total, remote.path, remote.size, offset)
            # 3) 下载（Range 续传）→ 校验 → 上传 → 清理
            self._progress.file_start(remote.path, remote.size, offset)
            started = time.monotonic()
            for attempt in (1, 2):
                try:
                    await self._source.download_file(repo_id, revision, remote, part, offset,
                                                     self._chunk_logger(remote, index, total, offset))
                    # 校验（sha256 全量读盘）无字节增量：切阶段并保活上报，避免长任务被判停滞
                    await self._progress.set_phase("verifying")
                    async with _activity(self._progress):
                        await asyncio.to_thread(self._verify, part, remote)
                    break
                except asyncio.CancelledError:
                    raise
                except RuntimeTaskError as exc:
                    # 校验和不匹配（镜像续传/Range 异常）：丢弃分片、从头重下一次
                    if attempt == 2 or exc.code != ErrorCode.CHECKSUM_MISMATCH:
                        logger.error(
                            "[PULLER DOWNLOAD ERROR] taskId=%s fileIndex=%s/%s path=%s error=%s",
                            task_id, index, total, remote.path, exc)
                        raise
                    logger.warning(
                        "[PULLER CHECKSUM RETRY] taskId=%s path=%s 丢弃分片从头重下（attempt=%s）",
                        task_id, remote.path, attempt)
                    part.unlink(missing_ok=True)
                    offset = 0
                except Exception as exc:  # noqa: BLE001 - 记录后交由上层统一失败处理
                    logger.error(
                        "[PULLER DOWNLOAD ERROR] taskId=%s fileIndex=%s/%s path=%s error=%s",
                        task_id, index, total, remote.path, exc)
                    raise
            # 上传（大文件耗时且无字节增量）：切阶段并保活上报
            await self._progress.set_phase("uploading")
            async with _activity(self._progress):
                await asyncio.to_thread(self._uploader.upload_file, object_key, part,
                                        self._resume.upload_state_path(target_uri, remote.path))
            part.unlink(missing_ok=True)
            await self._progress.complete_file(remote.path)
            elapsed = max(time.monotonic() - started, 1e-6)
            speed = remote.size / elapsed / 1e6 if remote.size else 0.0
            logger.info(
                "[PULLER DOWNLOAD COMPLETE] taskId=%s fileIndex=%s/%s path=%s duration=%.1fs avgSpeed=%.1fMB/s",
                task_id, index, total, remote.path, elapsed, speed)
            return ManifestEntry(remote.path, remote.size, remote.sha256, object_key)

    async def _stream_one(self, repo_id: str, revision: str | None, target_uri: str,
                          object_prefix: str, remote: RemoteFile,
                          index: int, total: int, object_key: str) -> ManifestEntry:
        """流式直传：源 HTTP 流按分片直传 MinIO，不落本地盘（sha256 边传边算）。

        分片续传由 MinIO multipart 状态驱动（``ensure_multipart`` 自愈/收养），
        失败或 Range 不可信时中止并重建（最多一次）。
        """
        task_id = getattr(self._progress, "task_id", "-")
        self._progress.file_start(remote.path, remote.size, 0)
        started = time.monotonic()
        log = self._chunk_logger(remote, index, total, 0)
        state_path = self._resume.upload_state_path(target_uri, remote.path)
        part_size = self._stream_part_size
        for attempt in (1, 2):
            upload_id, parts, state_file = await asyncio.to_thread(
                self._uploader.ensure_multipart, object_key, state_path, remote.size)
            next_part = 1
            while next_part in parts:
                next_part += 1
            start = (next_part - 1) * part_size

            async def on_part(part_number: int, data: bytes) -> None:
                etag = await asyncio.to_thread(self._uploader.upload_part,
                                               object_key, upload_id, part_number, data)
                parts[part_number] = etag
                await asyncio.to_thread(self._uploader.save_state,
                                        state_file, upload_id, parts, remote.size)
                await log(len(data))

            try:
                written, sha = await self._source.stream_parts(
                    repo_id, revision, remote, start, part_size, on_part)
            except (_RangeNotSatisfiable, _RangeMismatch):
                await asyncio.to_thread(self._uploader.abort_multipart, object_key, upload_id)
                state_file.unlink(missing_ok=True)
                if attempt == 1:
                    continue
                raise
            if remote.sha256 and sha and sha.lower() != remote.sha256.lower():
                raise RuntimeTaskError(ErrorCode.CHECKSUM_MISMATCH, f"checksum mismatch: {remote.path}")
            if remote.size and written != remote.size:
                raise RuntimeTaskError(ErrorCode.MODEL_DOWNLOAD_FAILED,
                                       f"size mismatch: {remote.path} {written}!={remote.size}")
            await asyncio.to_thread(self._uploader.complete_multipart, object_key, upload_id, parts)
            state_file.unlink(missing_ok=True)
            await self._progress.complete_file(remote.path)
            elapsed = max(time.monotonic() - started, 1e-6)
            speed = remote.size / elapsed / 1e6 if remote.size else 0.0
            logger.info(
                "[PULLER STREAM COMPLETE] taskId=%s fileIndex=%s/%s path=%s duration=%.1fs avgSpeed=%.1fMB/s resumed=%s",
                task_id, index, total, remote.path, elapsed, speed, start > 0)
            return ManifestEntry(remote.path, remote.size, remote.sha256, object_key)
        raise RuntimeError("unreachable")  # pragma: no cover

    def _chunk_logger(self, remote: RemoteFile, index: int, total: int, offset: int):
        """构造节流的字节进度回调（每秒最多一条日志）。"""
        task_id = getattr(self._progress, "task_id", "-")
        state = {"written": offset, "lastLog": 0.0}

        async def on_chunk(count: int) -> None:
            if count <= 0:              # 空 chunk（保活）：忽略，避免重复日志与无效计数
                return
            state["written"] += count
            now = time.monotonic()
            if now - state["lastLog"] >= _PROGRESS_LOG_INTERVAL_S:
                state["lastLog"] = now
                size = remote.size or 0
                written = state["written"]
                if size and written > size:
                    # 服务端未按 Range 返回等异常：按单文件口径钳制，仅告警一次
                    if not state.get("warnedOverrun"):
                        state["warnedOverrun"] = True
                        logger.warning(
                            "[PULLER PROGRESS OVERRUN] taskId=%s path=%s written=%s size=%s",
                            task_id, remote.path, written, size)
                    written = size
                percent = clamp_percent(written, size)
                logger.info(
                    "[PULLER DOWNLOAD PROGRESS] taskId=%s fileIndex=%s/%s path=%s "
                    "bytesDownloaded=%s totalBytes=%s percent=%.1f%%",
                    task_id, index, total, remote.path, written, size, percent)
            await self._on_chunk(count, remote.path)

        return on_chunk

    async def _on_chunk(self, count: int, file_key: str) -> None:
        self._check_cancel()
        await self._progress.add_bytes(count, file_key)

    def _check_cancel(self) -> None:
        if self._cancel.is_set():
            raise asyncio.CancelledError("pull cancelled")

    @staticmethod
    def _verify(part: Path, remote: RemoteFile) -> None:
        """LFS 文件用 sha256(oid) 校验；失败视为可重试错误。"""
        if not remote.sha256:
            return
        if _sha256_file(part) != remote.sha256:
            raise RuntimeTaskError(ErrorCode.CHECKSUM_MISMATCH, f"checksum mismatch: {remote.path}")


def _sha256_file(path: Path) -> str:
    """计算文件 sha256（1MB 分块）。"""
    digest = hashlib.sha256()
    with path.open("rb") as handle:
        for block in iter(lambda: handle.read(1024 * 1024), b""):
            digest.update(block)
    return digest.hexdigest()
