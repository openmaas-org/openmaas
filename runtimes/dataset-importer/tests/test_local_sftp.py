# AI-MaaS - AI Model as a Service Platform
# Copyright (c) 2026 清如许 <solomonxu@163.com>
# SPDX-License-Identifier: Apache-2.0

"""本地挂载路径源与 SFTP 源的基础行为。"""

from __future__ import annotations

from pathlib import Path

import pytest

from dataset_importer.fetcher import LocalPathFetcher, SftpFetcher


def _tree(root: Path) -> None:
    (root / "a.jsonl").write_text('{"a":1}\n', encoding="utf-8")
    (root / "sub").mkdir()
    (root / "sub" / "b.jsonl").write_text('{"b":1}\n', encoding="utf-8")
    (root / ".hidden").write_text("x", encoding="utf-8")
    (root / "notes.txt").write_text("hello\n", encoding="utf-8")


def test_local_list_download_and_offset(tmp_path):
    _tree(tmp_path)
    f = LocalPathFetcher(allowed_roots=[str(tmp_path)])
    files = dict(f.list_files(str(tmp_path), None, ["*.jsonl"]))
    assert files == {"a.jsonl": 8, "sub/b.jsonl": 8}
    # 下载
    target = tmp_path / "out" / "a.bin"
    f.download_file(str(tmp_path), None, "a.jsonl", 8, target)
    assert target.read_bytes() == b'{"a":1}\n'
    # 流式（带偏移）
    stream = f.open_download(str(tmp_path), None, "a.jsonl", offset=2)
    assert b"".join(stream.iter_bytes(4)) == b'{"a":1}\n'[2:]
    stream.close()


def test_local_disallowed_root_blocked(tmp_path):
    allowed = tmp_path / "allowed"
    allowed.mkdir()
    outside = tmp_path / "outside"
    outside.mkdir()
    (outside / "x.jsonl").write_text("{}\n", encoding="utf-8")
    f = LocalPathFetcher(allowed_roots=[str(allowed)])
    with pytest.raises(RuntimeError):
        f.list_files(str(outside), None, None)
    # 未配置白名单直接禁用
    with pytest.raises(RuntimeError):
        LocalPathFetcher().list_files(str(allowed), None, None)


def test_local_single_file(tmp_path):
    path = tmp_path / "one.jsonl"
    path.write_text("{}\n", encoding="utf-8")
    f = LocalPathFetcher(allowed_roots=[str(tmp_path)])
    assert f.list_files(str(path), None, None) == [("one.jsonl", 3)]


def test_sftp_repo_id_parse():
    host, port, path = SftpFetcher._parse("sftp://alice@example.com:2222/data/set")
    assert (host, port, path) == ("example.com", 2222, "/data/set")
    with pytest.raises(RuntimeError):
        SftpFetcher._parse("http://example.com/x")
