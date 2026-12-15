# AI-MaaS - AI Model as a Service Platform
# Copyright (c) 2026 清如许 <solomonxu@163.com>
# SPDX-License-Identifier: Apache-2.0

"""倒排索引：BM25 构建/检索 + 端到端管线测试。"""

from __future__ import annotations

import asyncio
import json

from dataset_indexer import index as bm25
from dataset_indexer.handler import DatasetIndexHandler
from dataset_indexer.settings import IndexerSettings


class FakeStorage:
    def __init__(self, objects: dict[str, bytes]) -> None:
        self.objects = objects
        self.puts: dict[str, bytes] = {}

    def list_objects(self, bucket: str, prefix: str) -> list[str]:
        return sorted(k for k in self.objects if k.startswith(prefix))

    def get_bytes(self, bucket: str, key: str, offset: int = 0, length: int | None = None) -> bytes:
        data = self.objects[key]
        return data[offset: offset + length if length is not None else None]

    def object_size(self, bucket: str, key: str) -> int:
        return len(self.objects[key])

    def put_bytes(self, bucket: str, key: str, data: bytes, content_type: str = "application/json") -> str:
        self.puts[key] = data
        self.objects[key] = data
        return f"s3://{bucket}/{key}"

    def download(self, bucket: str, key: str, dest) -> None:
        dest.write_bytes(self.objects[key])


class FakeConnector:
    def __init__(self) -> None:
        self.results: list[tuple] = []

    async def report_ack(self, task_id, accepted, reason=None):
        pass

    async def report_progress(self, task_id, phase, progress, **kwargs):
        pass

    async def report_result(self, task_id, status, **kwargs):
        self.results.append((task_id, status, kwargs))

    async def report_error(self, task_id, code, message, detail=None):
        self.results.append((task_id, "error", {"code": code, "message": message}))


class FakeCtx:
    def __init__(self, task_id: str, spec: dict, timeout: float = 60.0) -> None:
        self.task_id = task_id
        self.spec = spec
        self.timeout_seconds = timeout


def _settings(**kw) -> IndexerSettings:
    return IndexerSettings(minio_endpoint="localhost:9000", tenant_id=0, **kw)


def _spec(spec: dict):
    from maas_runtime.protocol import WsPayloads

    return WsPayloads.DatasetIndexSpec.model_validate(spec)


def test_bm25_build_and_search():
    texts = ["the cat sat on the mat", "the dog sat", "cat dog cat"]
    idx = bm25.build_index(texts)
    hits = bm25.search(idx, "cat", top_k=3)
    assert hits and hits[0]["id"] in (0, 2)
    assert hits[0]["score"] > 0


def test_pipeline_builds_index():
    prefix = "datasets/t/1/v1/"
    out = "datasets/t/1/v1/_index_out/"
    body = b'{"text":"hello world"}\n{"text":"hello there"}\n{"text":"bye"}\n'
    storage = FakeStorage({prefix + "data.jsonl": body})
    connector = FakeConnector()
    handler = DatasetIndexHandler(connector, _settings(), storage)
    spec = {"datasetId": 1, "version": 1,
            "storagePrefix": "s3://maas-datasets/" + prefix,
            "outputPrefix": "s3://maas-datasets/" + out,
            "options": {"textFields": ["text"]}}
    asyncio.run(handler._run_pipeline(FakeCtx("1", spec), _spec(spec)))
    assert out + "1/index.json" in storage.puts
    report = json.loads(storage.puts[out + "1/report.json"])
    assert report["docCount"] == 3
    idx = json.loads(storage.puts[out + "1/index.json"])
    hits = bm25.search(idx, "hello", top_k=2)
    assert len(hits) == 2
