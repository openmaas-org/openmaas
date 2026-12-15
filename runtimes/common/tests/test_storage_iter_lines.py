# AI-MaaS - AI Model as a Service Platform
# Copyright (c) 2026 清如许 <solomonxu@163.com>
# SPDX-License-Identifier: Apache-2.0

"""storage.iter_lines：正常按行解析 + 无换行超长的缓冲上限（防内存打满）。"""

from __future__ import annotations

from maas_runtime.storage import MinioStorage


class _Resp:
    """模拟 minio get_object 返回：stream 分块产出。"""

    def __init__(self, data: bytes, chunk: int) -> None:
        self._data, self._chunk = data, chunk

    def stream(self, size: int):
        for i in range(0, len(self._data), size):
            yield self._data[i:i + size]

    def close(self) -> None:  # pragma: no cover - 接口对齐
        pass

    def release_conn(self) -> None:  # pragma: no cover - 接口对齐
        pass


class _Client:
    def __init__(self, data: bytes) -> None:
        self._data = data

    def get_object(self, bucket: str, name: str, **kw):
        return _Resp(self._data, 1024)


def _storage_with(data: bytes) -> MinioStorage:
    st = MinioStorage.__new__(MinioStorage)   # 跳过 __init__，避免依赖 minio
    st._client = _Client(data)
    return st


def test_iter_lines_splits_lines() -> None:
    st = _storage_with(b"a\nb\nc\n")
    assert list(st.iter_lines("b", "o")) == ["a", "b", "c"]


def test_iter_lines_bounds_no_newline() -> None:
    # 1MiB 无换行数据，上限 256KiB → 应被切成多段，内存不随文件增长
    st = _storage_with(b"x" * (1024 * 1024))
    lines = list(st.iter_lines("b", "o", chunk_size=64 * 1024, max_buf_bytes=256 * 1024))
    assert len(lines) >= 4
    assert "".join(lines) == "x" * (1024 * 1024)
