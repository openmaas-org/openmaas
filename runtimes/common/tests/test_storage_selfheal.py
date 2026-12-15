# AI-MaaS - AI Model as a Service Platform
# Copyright (c) 2026 清如许 <solomonxu@163.com>
# SPDX-License-Identifier: Apache-2.0

"""可恢复上传自愈：uploadId 过期/被中止（NoSuchUpload）→ 收养或重建并补缺失分片。"""

import json
import types
from pathlib import Path

from maas_runtime.storage import MinioStorage

_OBJ = "k/blob.bin"


class _Err(Exception):
    """模拟 minio.error.S3Error（仅需 .code）。"""

    def __init__(self, code: str = "NoSuchUpload") -> None:
        super().__init__(code)
        self.code = code


class _Fake:
    def __init__(self) -> None:
        self.counter = 0
        self.server_parts: dict[tuple[str, str], dict[int, str]] = {}
        self.uploaded: list[int] = []
        self.completed: list[int] | None = None
        self.stale: set[str] = set()          # list_parts 抛 NoSuchUpload 的 uploadId
        self.existing: list[types.SimpleNamespace] = []   # 可收养的未完成上传
        self.aborted: list[str] = []

    def _create_multipart_upload(self, bucket, obj, headers):
        self.counter += 1
        uid = f"uid-{self.counter}"
        self.server_parts[(obj, uid)] = {}
        return uid

    def _list_parts(self, bucket, obj, upload_id):
        if upload_id in self.stale:
            raise _Err("NoSuchUpload")
        parts = self.server_parts.get((obj, upload_id), {})
        return types.SimpleNamespace(
            parts=[types.SimpleNamespace(part_number=k, etag=v) for k, v in parts.items()])

    def _upload_part(self, bucket, obj, data, headers, upload_id, part_number):
        self.uploaded.append(part_number)
        self.server_parts.setdefault((obj, upload_id), {})[part_number] = f"etag-{part_number}"
        return f"etag-{part_number}"

    def _complete_multipart_upload(self, bucket, obj, upload_id, parts):
        self.completed = sorted(p.part_number for p in parts)

    def _abort_multipart_upload(self, bucket, obj, upload_id):
        self.aborted.append(upload_id)

    def _list_multipart_uploads(self, bucket, prefix=None):
        return types.SimpleNamespace(uploads=list(self.existing))


def _st() -> tuple[MinioStorage, _Fake]:
    st = MinioStorage.__new__(MinioStorage)
    fake = _Fake()
    st._client = fake
    return st, fake


def test_stale_upload_id_reinits_and_completes(tmp_path: Path):
    src = tmp_path / "blob.bin"
    src.write_bytes(b"x" * (12 * 1024 * 1024))
    state = tmp_path / "s.json"
    state.write_text(json.dumps({"uploadId": "stale", "parts": {"1": "old"}}), encoding="utf-8")

    st, fake = _st()
    fake.stale.add("stale")
    st.upload_resumable("b", _OBJ, src, state, part_size=5 * 1024 * 1024)

    assert fake.completed == [1, 2, 3]       # 自愈后重新上传全部缺失分片
    assert not state.exists()


def test_adopts_existing_incomplete_upload(tmp_path: Path):
    src = tmp_path / "blob.bin"
    src.write_bytes(b"x" * (12 * 1024 * 1024))
    state = tmp_path / "s.json"
    state.write_text(json.dumps({"uploadId": "stale", "parts": {}}), encoding="utf-8")

    st, fake = _st()
    fake.stale.add("stale")
    fake.existing = [types.SimpleNamespace(upload_id="uid-keep", object_name=_OBJ)]
    fake.server_parts[(_OBJ, "uid-keep")] = {1: "e1", 2: "e2"}   # 已存在分片可复用

    st.upload_resumable("b", _OBJ, src, state, part_size=5 * 1024 * 1024)

    assert fake.uploaded == [3]              # 仅补缺失的 part3（未重传 1/2）
    assert fake.completed == [1, 2, 3]


def test_part_no_such_upload_retries_once(tmp_path: Path):
    src = tmp_path / "blob.bin"
    src.write_bytes(b"x" * (12 * 1024 * 1024))
    state = tmp_path / "s.json"

    st, fake = _st()
    # 首个 uploadId 在第 2 分片时失效
    orig = fake._upload_part

    def flaky(bucket, obj, data, headers, upload_id, part_number):
        if upload_id == "uid-1" and part_number == 2:
            raise _Err("NoSuchUpload")
        return orig(bucket, obj, data, headers, upload_id, part_number)

    fake._upload_part = flaky  # type: ignore[method-assign]
    st.upload_resumable("b", _OBJ, src, state, part_size=5 * 1024 * 1024)

    assert fake.completed == [1, 2, 3]
    assert "uid-1" in fake.aborted            # 失效上传被中止清理
    assert not state.exists()
