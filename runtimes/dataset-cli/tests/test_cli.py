# AI-MaaS - AI Model as a Service Platform
# Copyright (c) 2026 清如许 <solomonxu@163.com>
# SPDX-License-Identifier: Apache-2.0

"""maas-dataset CLI 测试：文件收集、断点状态、整对象与分片上传（Mock 传输）。"""

from __future__ import annotations

import httpx

from maas_dataset_cli import state as upload_state
from maas_dataset_cli.uploader import collect_files, upload_all


def test_collect_files_include_exclude(tmp_path):
    (tmp_path / "a.jsonl").write_text("x", encoding="utf-8")
    (tmp_path / "sub").mkdir()
    (tmp_path / "sub" / "b.jsonl").write_text("y", encoding="utf-8")
    (tmp_path / "sub" / "c.txt").write_text("z", encoding="utf-8")
    (tmp_path / ".hidden").write_text("h", encoding="utf-8")

    files = collect_files([str(tmp_path)], ["*.jsonl"], None)
    assert [rel for _, rel in files] == ["a.jsonl", "sub/b.jsonl"]

    files2 = collect_files([str(tmp_path)], None, ["*.txt"])
    rels = sorted(rel for _, rel in files2)
    assert rels == ["a.jsonl", "sub/b.jsonl"]


def test_state_roundtrip(tmp_path, monkeypatch):
    monkeypatch.setenv("HOME", str(tmp_path))
    upload_state.save("ds1", "a.bin", 10, 111, {"key": "k", "uploadId": "u", "parts": {"1": "e"}})
    got = upload_state.load("ds1", "a.bin", 10, 111)
    assert got and got["key"] == "k"
    upload_state.clear("ds1", "a.bin", 10, 111)
    assert upload_state.load("ds1", "a.bin", 10, 111) is None


class _FakeGateway:
    def __init__(self) -> None:
        self.completed = None

    def init_upload(self, dataset_id, path, size):
        if size < 16:
            return {"key": f"k/{path}", "mode": "put",
                    "uploadUrl": f"https://minio.test/whole/{path}"}
        return {"key": f"k/{path}", "mode": "multipart", "uploadId": "u1",
                "partSize": 16, "partCount": (size + 15) // 16}

    def presign_part(self, dataset_id, key, upload_id, part_number):
        return f"https://minio.test/part/{part_number}?uid={upload_id}"

    def complete(self, dataset_id, key, upload_id, parts):
        self.completed = (key, upload_id, parts)


def _put_client(tmp_path):
    calls = {"n": 0}

    def handler(request: httpx.Request) -> httpx.Response:
        calls["n"] += 1
        return httpx.Response(200, headers={"ETag": f'"etag-{calls["n"]}"'})

    return httpx.Client(transport=httpx.MockTransport(handler)), calls


def test_upload_single_and_multipart(tmp_path, monkeypatch):
    monkeypatch.setenv("HOME", str(tmp_path / "home"))
    (tmp_path / "home").mkdir()
    small = tmp_path / "small.bin"
    small.write_bytes(b"0123456789")
    big = tmp_path / "big.bin"
    big.write_bytes(b"x" * 40)

    gateway = _FakeGateway()
    put_client, calls = _put_client(tmp_path)
    entries = upload_all(gateway, "ds1", [(small, "small.bin"), (big, "big.bin")],
                         part_size=16, concurrency=2, use_state=True, want_sha=False,
                         log=lambda _m: None, put_client=put_client)
    paths = sorted(e["path"] for e in entries)
    assert paths == ["big.bin", "small.bin"]
    # 整对象 1 次 + 分片 3 次 = 4 次 PUT
    assert calls["n"] == 4
    assert gateway.completed is not None
    assert len(gateway.completed[2]) == 3
