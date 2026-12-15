# AI-MaaS - AI Model as a Service Platform
# Copyright (c) 2026 清如许 <solomonxu@163.com>
# SPDX-License-Identifier: Apache-2.0

"""ParallelDownloader 单测：并行上传与校验失败（使用假实现，无外部依赖）。"""

from __future__ import annotations

import asyncio
import hashlib
from pathlib import Path

from model_puller.downloader import ParallelDownloader
from model_puller.pullers.base import RemoteFile
from model_puller.resume import ResumeManager

PREFIX = "base/tenant-0/9001/main/"
TARGET = "s3://maas-models/" + PREFIX


class _FakeSource:
    """按声明的 size 写入固定字节。"""

    async def download_file(self, repo_id, revision, remote, dest, offset, on_chunk):
        dest.parent.mkdir(parents=True, exist_ok=True)
        with dest.open("wb") as handle:
            handle.write(b"x" * remote.size)
        await on_chunk(remote.size)
        return remote.size


class _FakeUploader:
    def __init__(self) -> None:
        self.uploaded: dict[str, bytes] = {}

    def exists_with_size(self, object_key: str, size: int) -> bool:
        return False

    def upload_file(self, object_key: str, local: Path, state_path=None) -> str:
        self.uploaded[object_key] = Path(local).read_bytes()
        return object_key


class _FakeProgress:
    def __init__(self) -> None:
        self.bytes = 0
        self.files = 0

    async def add_bytes(self, count: int, file_key: str | None = None) -> None:
        self.bytes += count

    def file_start(self, file_key: str, total_bytes: int, resumed_bytes: int = 0) -> None:
        return None

    async def set_phase(self, phase: str) -> None:
        self.phase = phase

    async def flush(self, force: bool = False) -> None:
        return None

    def seed_resumed(self, resumed: int, file_key: str | None = None) -> None:
        self.bytes += resumed

    async def complete_file(self, file_key: str | None = None) -> None:
        self.files += 1


def test_parallel_download_uploads_all(tmp_path) -> None:
    async def scenario() -> None:
        files = [RemoteFile("a.bin", 3, None), RemoteFile("b.bin", 5, None)]
        uploader = _FakeUploader()
        progress = _FakeProgress()
        downloader = ParallelDownloader(_FakeSource(), uploader, ResumeManager(tmp_path),
                                        progress, 2, asyncio.Event())
        entries = await downloader.run("r", "main", TARGET, PREFIX, files)
        assert sorted(e.path for e in entries) == ["a.bin", "b.bin"]
        assert progress.files == 2 and progress.bytes == 8
        assert set(uploader.uploaded) == {PREFIX + "a.bin", PREFIX + "b.bin"}

    asyncio.run(scenario())


def test_checksum_mismatch_raises(tmp_path) -> None:
    async def scenario() -> None:
        files = [RemoteFile("a.bin", 3, "deadbeef")]
        downloader = ParallelDownloader(_FakeSource(), _FakeUploader(), ResumeManager(tmp_path),
                                        _FakeProgress(), 1, asyncio.Event())
        try:
            await downloader.run("r", "main", TARGET, PREFIX, files)
            raise AssertionError("expected checksum mismatch")
        except AssertionError:
            raise
        except Exception as exc:  # noqa: BLE001
            assert "checksum" in str(exc).lower()

    asyncio.run(scenario())


def test_checksum_mismatch_retries_from_scratch(tmp_path) -> None:
    """首次写入损坏内容 → 校验失败丢弃分片从头重下（第二次正确）并上传。"""
    good = b"correct-content"

    class _FlakySource:
        def __init__(self) -> None:
            self.calls = 0

        async def download_file(self, repo_id, revision, remote, dest, offset, on_chunk):
            self.calls += 1
            dest.parent.mkdir(parents=True, exist_ok=True)
            data = b"corrupt" if self.calls == 1 else good
            with dest.open("wb") as handle:
                handle.write(data)
            await on_chunk(len(data))
            return len(data)

    async def scenario() -> None:
        remote = RemoteFile("a.bin", len(good), hashlib.sha256(good).hexdigest())
        uploader = _FakeUploader()
        src = _FlakySource()
        downloader = ParallelDownloader(src, uploader, ResumeManager(tmp_path),
                                        _FakeProgress(), 1, asyncio.Event())
        entries = await downloader.run("r", "main", TARGET, PREFIX, [remote])
        assert src.calls == 2
        assert entries[0].path == "a.bin"
        assert uploader.uploaded[PREFIX + "a.bin"] == good

    asyncio.run(scenario())
