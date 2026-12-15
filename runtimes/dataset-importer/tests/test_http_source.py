# AI-MaaS - AI Model as a Service Platform
# Copyright (c) 2026 清如许 <solomonxu@163.com>
# SPDX-License-Identifier: Apache-2.0

"""通用 HTTP 源：清单/URL 列表/HTML 索引/glob、鉴权头与 SSRF 防护。"""

from __future__ import annotations

import hashlib

import httpx

from dataset_importer.fetcher import HttpSourceFetcher, _assert_host_allowed

_ALLOW = ["example.com"]


def test_manifest_url_listing_and_hashes(tmp_path):
    sha = hashlib.sha256(b"DATA").hexdigest()

    def handler(request: httpx.Request) -> httpx.Response:
        if request.url.path.endswith(".json"):
            return httpx.Response(200, json=[
                {"url": "a.bin", "size": 4, "sha256": sha},
                {"url": "sub/b.bin", "size": 8},
            ])
        return httpx.Response(200, content=b"DATA", headers={"content-length": "8"})

    f = HttpSourceFetcher(allowed_hosts=_ALLOW, transport=httpx.MockTransport(handler))
    files = f.list_files("https://example.com/meta/data.json", None, None)
    assert ("a.bin", 4) in files and ("sub/b.bin", 8) in files
    assert f.expected_hash("a.bin") == sha


def test_explicit_url_list_and_auth_header():
    seen = []

    def handler(request: httpx.Request) -> httpx.Response:
        seen.append((str(request.url), request.headers.get("authorization")))
        return httpx.Response(200, content=b"X")

    f = HttpSourceFetcher(authorization="Bearer secret", allowed_hosts=_ALLOW,
                          transport=httpx.MockTransport(handler))
    files = f.list_files("https://example.com/", None,
                         ["https://example.com/dir/x.bin", "https://example.com/y.bin"])
    assert files == [("dir/x.bin", 0), ("y.bin", 0)]
    # 下载时携带鉴权头
    f._download("https://example.com/", "", "dir/x.bin", 1, __import__("pathlib").Path("/tmp/x.bin"))
    assert seen and seen[0][1] == "Bearer secret"


def test_html_index_glob(tmp_path):
    def handler(request: httpx.Request) -> httpx.Response:
        p = request.url.path
        if p.endswith("/root/"):
            return httpx.Response(200, text='<a href="a.jsonl">a</a><a href="sub/">sub</a>')
        if p.endswith("/root/sub/"):
            return httpx.Response(200, text='<a href="b.jsonl">b</a><a href="c.txt">c</a>')
        return httpx.Response(404)

    f = HttpSourceFetcher(allowed_hosts=_ALLOW, transport=httpx.MockTransport(handler))
    files = f.list_files("https://example.com/root/", None, ["**/*.jsonl", "a.jsonl"])
    paths = sorted(p for p, _ in files)
    assert paths == ["a.jsonl", "sub/b.jsonl"]


def test_ssrf_blocks_private_by_default():
    import pytest
    with pytest.raises(RuntimeError):
        _assert_host_allowed("localhost", [])
    # 显式允许则放行
    _assert_host_allowed("localhost", ["localhost"])
