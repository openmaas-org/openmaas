# AI-MaaS - AI Model as a Service Platform
# Copyright (c) 2026 清如许 <solomonxu@163.com>
# SPDX-License-Identifier: Apache-2.0

"""ModelScope 源单测：懒导入、列文件/过滤、下载、错误映射、工厂。"""

from __future__ import annotations

import asyncio
import hashlib
import sys
import types
from pathlib import Path

import pytest

from model_puller.pullers.base import (
    AuthFailed,
    ChecksumError,
    NetworkError,
    RepoNotFound,
    SourceUnavailable,
)
from model_puller.pullers.factory import get_source
from model_puller.pullers.modelscope import ModelScopeSource
from model_puller.settings import PullerSettings


def _install_fake_modelscope(monkeypatch, files, download=None, raise_on_list=None, on_token=None):
    """注入 fake modelscope 模块（HubApi/model_file_download）。"""
    api_mod = types.ModuleType("modelscope.hub.api")
    file_mod = types.ModuleType("modelscope.hub.file_download")

    class HubApi:
        def get_model_files(self, model_id, revision=None, recursive=True):  # noqa: ARG002
            if raise_on_list:
                raise raise_on_list
            return files

    def model_file_download(model_id, file_path, revision=None, cache_dir=None, token=None):  # noqa: ARG001
        if on_token:
            on_token(token)
        return download(file_path) if download else file_path

    api_mod.HubApi = HubApi
    file_mod.model_file_download = model_file_download
    hub_mod = types.ModuleType("modelscope.hub")
    ms_mod = types.ModuleType("modelscope")
    for name, module in (("modelscope", ms_mod), ("modelscope.hub", hub_mod),
                         ("modelscope.hub.api", api_mod),
                         ("modelscope.hub.file_download", file_mod)):
        monkeypatch.setitem(sys.modules, name, module)
    monkeypatch.setattr(api_mod, "HubApi", HubApi)
    monkeypatch.setattr(file_mod, "model_file_download", model_file_download)


def test_not_installed(monkeypatch):
    monkeypatch.setitem(sys.modules, "modelscope", None)  # 触发 ImportError
    source = ModelScopeSource(None, None, None, False, 4096)
    with pytest.raises(SourceUnavailable, match="modelscope not installed"):
        asyncio.run(source.list_files("Qwen/Qwen2.5-0.5B", "master"))


def test_list_files_maps_and_filters(monkeypatch):
    files = [
        {"Path": "config.json", "Size": 100, "Sha256": "a"},
        {"Path": "model.safetensors", "Size": 200, "Sha256": "b"},
        {"Path": "pytorch_model.bin", "Size": 300, "Sha256": "c"},
        {"Path": ".gitattributes", "Size": 10, "Sha256": None},
        {"Path": "sub", "Size": 0, "Type": "tree"},
    ]
    _install_fake_modelscope(monkeypatch, files)
    source = ModelScopeSource(None, None, None, False, 4096)
    out = asyncio.run(source.list_files("Qwen/Qwen2.5-0.5B", "master",
                                        ["*.json", "*.safetensors", "*.bin"], ["*.bin"]))
    assert [f.path for f in out] == ["config.json", "model.safetensors"]
    assert out[0].sha256 == "a" and out[0].is_lfs


def test_default_filter_hides_dotfiles(monkeypatch):
    files = [{"Path": ".gitattributes", "Size": 1}, {"Path": "README.md", "Size": 2}]
    _install_fake_modelscope(monkeypatch, files)
    source = ModelScopeSource(None, None, None, False, 4096)
    out = asyncio.run(source.list_files("r/m", "master"))
    assert [f.path for f in out] == ["README.md"]


def test_download_streams_and_resumes(monkeypatch, tmp_path: Path):
    payload = b"x" * 1000
    cached = tmp_path / "cached.safetensors"
    cached.write_bytes(payload)
    _install_fake_modelscope(monkeypatch, [], download=lambda path: str(cached))
    source = ModelScopeSource(None, None, None, False, 256)

    chunks: list[int] = []

    async def on_chunk(n: int) -> None:
        chunks.append(n)

    from model_puller.pullers.base import RemoteFile

    dest = tmp_path / "out" / "model.safetensors"
    remote = RemoteFile(path="model.safetensors", size=len(payload),
                        sha256=hashlib.sha256(payload).hexdigest(), is_lfs=True)
    written = asyncio.run(source.download_file("r/m", "master", remote, dest, 0, on_chunk))
    assert written == 1000 and dest.read_bytes() == payload
    assert sum(chunks) == 1000

    # 续传：从 600 偏移追加
    dest.write_bytes(payload[:600])
    written2 = asyncio.run(source.download_file("r/m", "master", remote, dest, 600, on_chunk))
    assert written2 == 1000 and dest.read_bytes() == payload


def test_checksum_mismatch(monkeypatch, tmp_path: Path):
    cached = tmp_path / "c.safetensors"
    cached.write_bytes(b"abc")
    _install_fake_modelscope(monkeypatch, [], download=lambda path: str(cached))
    source = ModelScopeSource(None, None, None, False, 256)
    from model_puller.pullers.base import RemoteFile

    async def on_chunk(_: int) -> None:
        pass

    remote = RemoteFile(path="c.safetensors", size=3, sha256="deadbeef", is_lfs=True)
    with pytest.raises(ChecksumError):
        asyncio.run(source.download_file("r/m", "master", remote, tmp_path / "o", 0, on_chunk))


def test_private_token_forwarded(monkeypatch, tmp_path: Path):
    cached = tmp_path / "config.json"
    cached.write_bytes(b"{}")
    seen: list[str | None] = []
    _install_fake_modelscope(monkeypatch, [], download=lambda path: str(cached),
                             on_token=lambda token: seen.append(token))
    source = ModelScopeSource(None, "ms_private", None, False, 1024)
    from model_puller.pullers.base import RemoteFile

    async def on_chunk(_: int) -> None:
        pass

    remote = RemoteFile(path="config.json", size=2, sha256=None, is_lfs=False)
    asyncio.run(source.download_file("private/repo", "master", remote, tmp_path / "out", 0, on_chunk))
    assert seen == ["ms_private"]


def test_error_mapping(monkeypatch):
    source = ModelScopeSource(None, None, None, False, 4096)
    for exc, expected in ((Exception("404 Not Found"), RepoNotFound),
                          (Exception("401 unauthorized token"), AuthFailed),
                          (Exception("connection timeout"), NetworkError)):
        _install_fake_modelscope(monkeypatch, [], raise_on_list=exc)
        with pytest.raises(expected):
            asyncio.run(source.list_files("r/m", "master"))


def test_factory(monkeypatch):
    settings = PullerSettings(_env_file=None)
    assert get_source("hf", settings).__class__.__name__ == "HuggingFaceSource"
    assert get_source("modelscope", settings).__class__.__name__ == "ModelScopeSource"
    with pytest.raises(ValueError):
        get_source("s3", settings)


def test_revision_normalization():
    """平台默认占位版本（空/main/HEAD）归一为 ModelScope 默认分支 master。"""
    source = ModelScopeSource(None, None, None, False, 4096)
    assert source._normalize_revision(None) == "master"
    assert source._normalize_revision("") == "master"
    assert source._normalize_revision("  ") == "master"
    assert source._normalize_revision("main") == "master"
    assert source._normalize_revision("HEAD") == "master"
    assert source._normalize_revision("v1.0") == "v1.0"
    assert asyncio.run(source.resolve_revision("r/m", "main")) == "master"
