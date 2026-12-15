# AI-MaaS - AI Model as a Service Platform
# Copyright (c) 2026 清如许 <solomonxu@163.com>
# SPDX-License-Identifier: Apache-2.0

"""流式直传（stream-through）：源流按分片直传 MinIO，不落本地盘，支持 multipart 续传。"""

from __future__ import annotations

import asyncio
from pathlib import Path

from model_puller.downloader import ParallelDownloader
from model_puller.pullers.base import RemoteFile
from model_puller.resume import ResumeManager

PREFIX = "base/tenant-0/9001/main/"
TARGET = "s3://maas-models/" + PREFIX
PART = 5 * 1024 * 1024
SIZE = 12 * 1024 * 1024


class _FakeSource:
    """支持 stream_parts 的假源（is_lfs 由 RemoteFile 决定）。"""

    def __init__(self) -> None:
        self.start_seen: int | None = None

    async def stream_parts(self, repo_id, revision, remote, start_offset, part_size, on_part):
        self.start_seen = start_offset
        written = start_offset
        part_number = start_offset // part_size + 1
        while written < remote.size:
            length = min(part_size, remote.size - written)
            data = b"x" * length
            await on_part(part_number, data)
            part_number += 1
            written += length
        return written, None


class _FakeUploader:
    def __init__(self) -> None:
        self.parts_uploaded: list[int] = []
        self.completed_parts: list[int] | None = None
        self.state: dict = {}
        self.aborted: list[str] = []

    def exists_with_size(self, object_key: str, size: int) -> bool:
        return False

    def ensure_multipart(self, object_key, state_path, size):
        st = Path(state_path)
        st.parent.mkdir(parents=True, exist_ok=True)
        return "uid-1", dict(self.state), st

    def upload_part(self, object_key, upload_id, part_number, data) -> str:
        self.parts_uploaded.append(part_number)
        return f"etag-{part_number}"

    def save_state(self, state_file, upload_id, parts, size) -> None:
        self.state = dict(parts)

    def complete_multipart(self, object_key, upload_id, parts) -> str:
        self.completed_parts = sorted(parts)
        return object_key

    def abort_multipart(self, object_key, upload_id) -> None:
        self.aborted.append(upload_id)

    def object_uri(self, object_key: str) -> str:
        return f"s3://maas-models/{object_key}"


class _FakeProgress:
    task_id = "t1"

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

    async def complete_file(self, file_key: str | None = None) -> None:
        self.files += 1


def _file() -> RemoteFile:
    return RemoteFile(path="model-00001.safetensors", size=SIZE, sha256=None, is_lfs=True)


def _run(tmp_path: Path, uploader: _FakeUploader, source: _FakeSource):
    dl = ParallelDownloader(source, uploader, ResumeManager(tmp_path), _FakeProgress(), 1,
                            asyncio.Event(), stream_upload=True, stream_part_size=PART)
    return asyncio.run(dl.run("r", "main", TARGET, PREFIX, [_file()]))


def test_stream_upload_no_local_file(tmp_path: Path):
    uploader, source = _FakeUploader(), _FakeSource()
    entries = _run(tmp_path, uploader, source)

    assert uploader.parts_uploaded == [1, 2, 3]      # 3 分片直传
    assert uploader.completed_parts == [1, 2, 3]
    assert source.start_seen == 0
    assert not list(tmp_path.rglob("*.part"))        # 不落本地盘
    assert entries[0].object_key.endswith("model-00001.safetensors")


def test_stream_upload_resumes_from_existing_parts(tmp_path: Path):
    uploader, source = _FakeUploader(), _FakeSource()
    uploader.state = {1: "etag-1", 2: "etag-2"}       # MinIO 已有分片 → 从 part3 继续
    _run(tmp_path, uploader, source)

    assert source.start_seen == 2 * PART             # 起点对齐到已上传分片末尾
    assert uploader.parts_uploaded == [3]            # 仅补缺失分片
    assert uploader.completed_parts == [1, 2, 3]
