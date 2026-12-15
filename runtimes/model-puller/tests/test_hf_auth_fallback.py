# AI-MaaS - AI Model as a Service Platform
# Copyright (c) 2026 清如许 <solomonxu@163.com>
# SPDX-License-Identifier: Apache-2.0

"""HF gated/private 鉴权：镜像 403 同源回退官方，官方仍失败则给出可操作错误。"""

from __future__ import annotations

import asyncio
from pathlib import Path

import pytest

from model_puller.pullers.base import AuthFailed, RemoteFile
from model_puller.pullers.huggingface import HuggingFaceSource


class _Resp:
    def __init__(self, status: int, body: bytes = b"", headers: dict | None = None) -> None:
        self.status_code = status
        self._body = body
        self.headers = headers or {}

    def raise_for_status(self) -> None:
        raise RuntimeError(f"HTTP {self.status_code}")

    async def aiter_bytes(self, chunk_size: int = 0):
        if self._body:
            yield self._body


class _Ctx:
    def __init__(self, resp: _Resp) -> None:
        self._resp = resp

    async def __aenter__(self):
        return self._resp

    async def __aexit__(self, *args):
        return False


def _source(token: str | None = "hf_token") -> HuggingFaceSource:
    return HuggingFaceSource("https://hf-mirror.com", token, 1024, 2, 0.01, 1.0, 1.0,
                             official_endpoint="https://huggingface.co")


def test_mirror_403_falls_back_to_official(tmp_path: Path) -> None:
    src = _source()
    calls: list[str] = []

    class _Client:
        def stream(self, method, url, headers=None):
            calls.append(url)
            if "hf-mirror.com" in url:
                return _Ctx(_Resp(403))
            return _Ctx(_Resp(200, b"weights"))

    src._client = _Client()
    remote = RemoteFile("model.safetensors", 7, None)
    written = asyncio.run(src.download_file("o/m", "main", remote, tmp_path / "f.part", 0,
                                            lambda n: asyncio.sleep(0)))
    assert written == 7
    assert (tmp_path / "f.part").read_bytes() == b"weights"
    assert "hf-mirror.com" in calls[0]
    assert "huggingface.co" in calls[1]
    assert len(calls) == 2


def test_official_403_is_not_retried(tmp_path: Path) -> None:
    src = HuggingFaceSource("https://huggingface.co", "bad", 1024, 3, 0.01, 1.0, 1.0)
    calls: list[str] = []

    class _Client:
        def stream(self, method, url, headers=None):
            calls.append(url)
            return _Ctx(_Resp(403))

    src._client = _Client()
    remote = RemoteFile("model.safetensors", 7, None)
    with pytest.raises(AuthFailed, match="license"):
        asyncio.run(src.download_file("o/m", "main", remote, tmp_path / "f.part", 0,
                                      lambda n: asyncio.sleep(0)))
    assert len(calls) == 1


def test_stream_parts_falls_back_to_official() -> None:
    src = _source()
    calls: list[str] = []
    parts: list[tuple[int, bytes]] = []

    class _Client:
        def stream(self, method, url, headers=None):
            calls.append(url)
            if "hf-mirror.com" in url:
                return _Ctx(_Resp(403))
            return _Ctx(_Resp(200, b"weights"))

    src._client = _Client()
    remote = RemoteFile("model.safetensors", 7, None)

    async def on_part(number: int, data: bytes) -> None:
        parts.append((number, data))

    written, _ = asyncio.run(src.stream_parts("o/m", "main", remote, 0, 16, on_part))
    assert written == 7
    assert parts == [(1, b"weights")]
    assert "huggingface.co" in calls[1]
