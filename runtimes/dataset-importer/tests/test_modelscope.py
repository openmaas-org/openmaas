# AI-MaaS - AI Model as a Service Platform
# Copyright (c) 2026 清如许 <solomonxu@163.com>
# SPDX-License-Identifier: Apache-2.0

"""ModelScope 抓取器：分页列表、查询式下载、302→CDN 保留 Range、sha256。"""

from __future__ import annotations

import hashlib
import urllib.parse

from dataset_importer.fetcher import ModelScopeHttpFetcher

_SHA_A = hashlib.sha256(b"AAAA").hexdigest()
_SHA_B = hashlib.sha256(b"BBBBBB").hexdigest()


def _tree_payload(page: int) -> dict:
    if page == 1:
        return {"Code": 200, "Data": {"TotalCount": 3, "Files": [
            {"Path": "a.txt", "Size": 4, "Type": "blob", "Sha256": _SHA_A},
            {"Path": "sub", "Size": 0, "Type": "tree"},
        ]}}
    if page == 2:
        return {"Code": 200, "Data": {"TotalCount": 3, "Files": [
            {"Path": "b.bin", "Size": 6, "Type": "blob", "Sha256": _SHA_B, "IsLFS": True},
            {"Path": ".hidden", "Size": 1, "Type": "blob"},
        ]}}
    return {"Code": 200, "Data": {"TotalCount": 3, "Files": []}}


def test_modelscope_list_pagination_and_hashes():
    import httpx

    def handler(request: httpx.Request) -> httpx.Response:
        q = urllib.parse.parse_qs(request.url.query.decode())
        page = int(q.get("PageNumber", ["1"])[0])
        assert q.get("Revision", [""])[0] == "master"
        return httpx.Response(200, json=_tree_payload(page))

    f = ModelScopeHttpFetcher("https://modelscope.cn",
                              transport=httpx.MockTransport(handler))
    files = f.list_files("ns/name", "main", None)  # main → master
    assert files == [("a.txt", 4), ("b.bin", 6)]  # 目录/隐藏文件被过滤
    assert f.expected_hash("a.txt") == _SHA_A
    assert f.expected_hash("b.bin") == _SHA_B


def test_modelscope_download_302_to_cdn_preserves_range(tmp_path):
    import httpx

    seen = []

    def handler(request: httpx.Request) -> httpx.Response:
        seen.append((request.url.host, request.headers.get("range")))
        if request.url.host == "modelscope.cn":
            return httpx.Response(302, headers={"location": "https://cdn.test/blob/b.bin"})
        return httpx.Response(206, content=b"MOREDATA",
                              headers={"content-range": "bytes=2-9/10"})

    f = ModelScopeHttpFetcher("https://modelscope.cn",
                              transport=httpx.MockTransport(handler))
    part = tmp_path / "b.bin.part"
    part.write_bytes(b"AB")  # offset=2 → 应携带 Range，且 302 后仍保留
    f._download("ns/name", "master", "b.bin", 10, tmp_path / "b.bin")
    assert seen[0] == ("modelscope.cn", "bytes=2-")
    assert seen[1] == ("cdn.test", "bytes=2-")
    assert (tmp_path / "b.bin").read_bytes() == b"ABMOREDATA"


def test_modelscope_normalize_revision():
    f = ModelScopeHttpFetcher("https://modelscope.cn")
    assert f.normalize_revision(None) == "master"
    assert f.normalize_revision("main") == "master"
    assert f.normalize_revision("HEAD") == "master"
    assert f.normalize_revision("v1.0") == "v1.0"
