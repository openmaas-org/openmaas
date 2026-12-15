# AI-MaaS - AI Model as a Service Platform
# Copyright (c) 2026 清如许 <solomonxu@163.com>
# SPDX-License-Identifier: Apache-2.0

"""大文件流式分片直传：不落盘、断点续传、sha256 校验。"""

from __future__ import annotations

import hashlib
from pathlib import Path

from dataset_importer.handler import ImportTaskHandler
from dataset_importer.settings import ImporterSettings

_PART = 5 * 1024 * 1024
_SIZE = _PART + 1234  # 两片，末片不足整片
_CONTENT = bytes((i % 251) for i in range(_SIZE))
_SHA = hashlib.sha256(_CONTENT).hexdigest()


class _Response:
    """模拟 httpx 流式响应，支持按 offset 的 Range 语义。"""

    def __init__(self, content: bytes, offset: int) -> None:
        self._data = content[offset:]
        self.closed = False

    def iter_bytes(self, chunk: int):
        for start in range(0, len(self._data), chunk):
            yield self._data[start:start + chunk]

    def close(self) -> None:
        self.closed = True


class _Fetcher:
    """记录 open_download 的 offset；可注入首跳失败以验证续传。"""

    def __init__(self, fail_part_at: int | None = None, expected: str | None = _SHA) -> None:
        self.offsets: list[int] = []
        self._fail = fail_part_at
        self._expected = expected

    def expected_hash(self, rel: str) -> str | None:
        return self._expected

    def open_download(self, repo_id, revision, rel_path, offset=0):
        self.offsets.append(offset)
        return _Response(_CONTENT, offset)


class _Storage:
    """内存 MinIO：模拟分片上传、侧车状态与对象校验。"""

    def __init__(self, fail_part_at: int | None = None) -> None:
        self._multiparts: dict[tuple, dict[int, bytes]] = {}
        self.objects: dict[tuple[str, str], bytes] = {}
        self.kv: dict[tuple[str, str], bytes] = {}
        self._fail_part_at = fail_part_at
        self._failed_once = False
        self.uploads_seen: list[int] = []
        self.stale_ids: set[str] = set()
        self.adopted: str | None = None
        self.sha256_calls = 0

    def get_json(self, bucket, object_name):
        import json
        raw = self.kv.get((bucket, object_name))
        return json.loads(raw) if raw else None

    def put_bytes(self, bucket, object_name, data, content_type="application/json"):
        self.kv[(bucket, object_name)] = data
        return f"s3://{bucket}/{object_name}"

    def remove(self, bucket, object_name):
        self.objects.pop((bucket, object_name), None)
        self.kv.pop((bucket, object_name), None)

    def object_size(self, bucket, object_name):
        return len(self.objects[(bucket, object_name)])

    def object_sha256(self, bucket, object_name):
        self.sha256_calls += 1
        return hashlib.sha256(self.objects[(bucket, object_name)]).hexdigest()

    def initiate_multipart(self, bucket, object_name):
        uid = f"uid-{len(self._multiparts) + 1}"
        self._multiparts[(bucket, object_name, uid)] = {}
        return uid

    def list_parts(self, bucket, object_name, upload_id):
        if upload_id in self.stale_ids:
            raise RuntimeError("NoSuchUpload")
        return {pn: f"etag-{pn}" for pn in self._multiparts[(bucket, object_name, upload_id)]}

    def adopt_upload(self, bucket, object_name):
        return self.adopted

    def upload_part(self, bucket, object_name, upload_id, part_number, data):
        if (self._fail_part_at == part_number and not self._failed_once):
            self._failed_once = True
            raise RuntimeError("injected part failure")
        self.uploads_seen.append(part_number)
        self._multiparts[(bucket, object_name, upload_id)][part_number] = data
        return f"etag-{part_number}"

    def complete_multipart(self, bucket, object_name, upload_id, parts):
        chunks = self._multiparts[(bucket, object_name, upload_id)]
        self.objects[(bucket, object_name)] = b"".join(chunks[pn] for pn in sorted(chunks))
        del self._multiparts[(bucket, object_name, upload_id)]
        return "etag-done"


def _handler(fetcher: _Fetcher, storage: _Storage) -> ImportTaskHandler:
    settings = ImporterSettings(part_size_bytes=_PART, file_max_retries=3, _env_file=None)
    return ImportTaskHandler(object(), settings, storage, fetcher)


def test_stream_upload_not_landing_and_verifies() -> None:
    """大文件分片直传：不落盘、分两片、sha256 校验通过、侧车清理。"""
    fetcher, storage = _Fetcher(), _Storage()
    handler = _handler(fetcher, storage)
    bump: list[int] = []
    handler._stream_upload(fetcher, _spec(), "b", "tenant-0/ds/v1/", "big.bin", _SIZE, bump.append, lambda _n: None)

    assert fetcher.offsets == [0]
    assert sorted(storage.uploads_seen) == [1, 2]
    assert storage.objects[("b", "tenant-0/ds/v1/big.bin")] == _CONTENT
    assert ("b", "tenant-0/ds/v1/_resume/big.bin.json") not in storage.kv
    assert sum(bump) == _SIZE


def test_stream_upload_resumes_after_part_failure() -> None:
    """分片失败后重试：保留分片、以 Range 从已传偏移续传（不重下第一片）。"""
    fetcher, storage = _Fetcher(), _Storage(fail_part_at=2)
    handler = _handler(fetcher, storage)
    seeded: list[int] = []
    handler._stream_upload(fetcher, _spec(), "b", "tenant-0/ds/v1/", "big.bin", _SIZE,
                           lambda _n: None, seeded.append)

    assert storage.objects[("b", "tenant-0/ds/v1/big.bin")] == _CONTENT
    # 第二次以 offset=第一片大小 续传，且续传字节计入进度（seed）
    assert fetcher.offsets == [0, _PART]
    assert seeded == [_PART]


def _spec():
    from maas_runtime.protocol import WsPayloads
    return WsPayloads.PullSpec(source="hf", repoId="org/dataset", revision="main",
                               files=None, targetUri="s3://b/tenant-0/ds/v1/")


def test_stream_verifies_on_the_fly_no_object_read() -> None:
    """边传边算 sha256：校验通过且**不**读取 MinIO 对象（省一次全量读）。"""
    fetcher, storage = _Fetcher(), _Storage()
    handler = _handler(fetcher, storage)
    handler._stream_upload(fetcher, _spec(), "b", "tenant-0/ds/v1/", "big.bin", _SIZE,
                           lambda _n: None, lambda _n: None)
    assert storage.sha256_calls == 0                      # 未读对象
    assert storage.objects[("b", "tenant-0/ds/v1/big.bin")] == _CONTENT


def test_stream_falls_back_to_object_verify_when_resumed() -> None:
    """续传起点>0 无法边传边算 → 回退对象校验（读 MinIO 一次）。"""
    fetcher, storage = _Fetcher(), _Storage(fail_part_at=2)   # 首次 part2 失败 → 续传
    handler = _handler(fetcher, storage)
    handler._stream_upload(fetcher, _spec(), "b", "tenant-0/ds/v1/", "big.bin", _SIZE,
                           lambda _n: None, lambda _n: None)
    assert storage.sha256_calls == 1


def test_stream_adopts_existing_upload_and_reuses_parts() -> None:
    """uploadId 失效：收养现存未完成上传，复用其分片，仅补缺失分片。"""
    fetcher, storage = _Fetcher(), _Storage()
    obj = "tenant-0/ds/v1/big.bin"
    # 侧车指向失效 uploadId
    storage.kv[("b", "tenant-0/ds/v1/_resume/big.bin.json")] = (
        b'{"uploadId":"stale","size":' + str(_SIZE).encode() + b',"partSize":' + str(_PART).encode() + b'}')
    storage.stale_ids.add("stale")
    # 现存可收养上传（已有 part1）
    storage.adopted = "uid-keep"
    storage._multiparts[("b", obj, "uid-keep")] = {1: _CONTENT[:_PART]}

    handler = _handler(fetcher, storage)
    handler._stream_upload(fetcher, _spec(), "b", "tenant-0/ds/v1/", "big.bin", _SIZE,
                           lambda _n: None, lambda _n: None)

    assert fetcher.offsets == [_PART]                     # 从已传分片末尾续传
    assert storage.uploads_seen == [2]                    # 仅补 part2
    assert storage.objects[("b", obj)] == _CONTENT
