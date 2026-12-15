"""断点下载：416 重置重下；服务端忽略 Range（200）时覆盖写。"""

import asyncio
from pathlib import Path

import pytest

from model_puller.pullers.huggingface import (
    HuggingFaceSource, _RangeMismatch, _RangeNotSatisfiable, _range_starts_at,
)
from model_puller.pullers.base import RemoteFile


def _src():
    return HuggingFaceSource("https://hf-mirror.com", None, 1024, 2, 0.01, 1.0, 1.0)


class _Resp:
    def __init__(self, status, body=b"", headers=None):
        self.status_code = status
        self._body = body
        self.headers = headers or {}

    def raise_for_status(self):
        raise RuntimeError(f"HTTP {self.status_code}")

    async def aiter_bytes(self, chunk_size=0):
        yield self._body


class _Ctx:
    def __init__(self, resp):
        self._resp = resp

    async def __aenter__(self):
        return self._resp

    async def __aexit__(self, *a):
        return False


def test_200_ignores_range_overwrites(tmp_path: Path, monkeypatch):
    src = _src()
    dest = tmp_path / "f.part"
    dest.write_bytes(b"OLDDATA-XX")

    class _Client:
        def stream(self, method, url, headers=None):
            return _Ctx(_Resp(200, b"NEWDATA"))

    src._client = _Client()
    written = asyncio.run(src._stream_once("http://x", dest, 8, lambda n: asyncio.sleep(0)))
    assert written == 7
    assert dest.read_bytes() == b"NEWDATA"  # 从头覆盖，不拼接旧数据


def test_416_raises_range_not_satisfiable(tmp_path: Path):
    src = _src()
    dest = tmp_path / "f.part"
    dest.write_bytes(b"abc")

    class _Client:
        def stream(self, method, url, headers=None):
            return _Ctx(_Resp(416))

    src._client = _Client()
    with pytest.raises(_RangeNotSatisfiable):
        asyncio.run(src._stream_once("http://x", dest, 3, lambda n: asyncio.sleep(0)))


def test_download_file_restarts_on_416(tmp_path: Path, monkeypatch):
    src = _src()
    dest = tmp_path / "f.part"
    dest.write_bytes(b"stale")
    calls = {"n": 0}

    async def _once(url, d, offset, on_chunk, *args):
        calls["n"] += 1
        if calls["n"] == 1:
            raise _RangeNotSatisfiable()
        assert offset == 0 and not dest.exists()  # 已重置
        return 5

    monkeypatch.setattr(src, "_stream_once", _once)
    remote = RemoteFile(path="m.safetensors", size=100, sha256=None, is_lfs=False)
    written = asyncio.run(src.download_file("o/m", "main", remote, dest, 60, lambda n: asyncio.sleep(0)))
    assert written == 5
    assert calls["n"] == 2


def test_range_starts_at_parsing():
    assert _range_starts_at("bytes 100-199/2000", 100) is True
    assert _range_starts_at("bytes 0-99/2000", 100) is False
    assert _range_starts_at("nonsense", 100) is True  # 无法解析时不强制重下


def test_206_content_range_mismatch_raises(tmp_path: Path):
    src = _src()
    dest = tmp_path / "f.part"
    dest.write_bytes(b"abc")

    class _Client:
        def stream(self, method, url, headers=None):
            return _Ctx(_Resp(206, b"XYZ", headers={"content-range": "bytes 0-2/100"}))

    src._client = _Client()
    with pytest.raises(_RangeMismatch):
        asyncio.run(src._stream_once("http://x", dest, 3, lambda n: asyncio.sleep(0)))


def test_206_content_range_ok_appends(tmp_path: Path):
    src = _src()
    dest = tmp_path / "f.part"
    dest.write_bytes(b"abc")

    class _Client:
        def stream(self, method, url, headers=None):
            return _Ctx(_Resp(206, b"DEF", headers={"content-range": "bytes 3-5/6"}))

    src._client = _Client()
    written = asyncio.run(src._stream_once("http://x", dest, 3, lambda n: asyncio.sleep(0)))
    assert written == 6
    assert dest.read_bytes() == b"abcDEF"


def test_download_file_restarts_on_range_mismatch(tmp_path: Path, monkeypatch):
    src = _src()
    dest = tmp_path / "f.part"
    dest.write_bytes(b"stale")
    calls = {"n": 0}

    async def _once(url, d, offset, on_chunk, *args):
        calls["n"] += 1
        if calls["n"] == 1:
            raise _RangeMismatch()
        assert offset == 0 and not dest.exists()
        return 7

    monkeypatch.setattr(src, "_stream_once", _once)
    remote = RemoteFile(path="m.safetensors", size=100, sha256=None, is_lfs=False)
    written = asyncio.run(src.download_file("o/m", "main", remote, dest, 60, lambda n: asyncio.sleep(0)))
    assert written == 7 and calls["n"] == 2


def test_stream_stops_at_known_size(tmp_path: Path):
    """服务端发完字节后不结束（持续空 chunk）时，按已知大小主动停止。"""
    src = _src()
    dest = tmp_path / "f.part"

    class _EndlessResp(_Resp):
        async def aiter_bytes(self, chunk_size=0):
            yield b"abc"
            yield b"def"
            while True:                       # 模拟保活空 chunk，永不结束
                yield b""

    class _Client:
        def stream(self, method, url, headers=None):
            return _Ctx(_EndlessResp(200))

    src._client = _Client()
    written = asyncio.run(src._stream_once("http://x", dest, 0,
                                           lambda n: asyncio.sleep(0), 6))
    assert written == 6
    assert dest.read_bytes() == b"abcdef"


def test_download_file_skips_when_complete(tmp_path: Path):
    """本地分片已完整（offset==size）：不重下，直接返回（进入校验/上传）。"""
    src = _src()
    dest = tmp_path / "f.part"
    dest.write_bytes(b"abcdef")
    remote = RemoteFile(path="f", size=6, sha256=None)
    written = asyncio.run(src.download_file("r", "main", remote, dest, 6,
                                            lambda n: asyncio.sleep(0)))
    assert written == 6
