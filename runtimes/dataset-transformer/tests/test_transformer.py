# AI-MaaS - AI Model as a Service Platform
# Copyright (c) 2026 清如许 <solomonxu@163.com>
# SPDX-License-Identifier: Apache-2.0

"""数据集派生处理：操作纯函数 + 端到端管线测试。"""

from __future__ import annotations

import asyncio
import json

from dataset_transformer import ops
from dataset_transformer.handler import DatasetTransformHandler
from pathlib import Path

from maas_runtime.errors import RuntimeTaskError
from dataset_transformer.settings import TransformerSettings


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

    def remove(self, bucket: str, key: str) -> None:
        self.objects.pop(key, None)
        self.puts.pop(key, None)

    def upload(self, bucket: str, key: str, path) -> str:
        data = Path(path).read_bytes()
        self.puts[key] = data
        self.objects[key] = data
        return f"s3://{bucket}/{key}"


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


def _settings(**kw) -> TransformerSettings:
    return TransformerSettings(minio_endpoint="localhost:9000", tenant_id=0, **kw)


def _spec(spec: dict):
    from maas_runtime.protocol import WsPayloads

    return WsPayloads.DatasetTransformSpec.model_validate(spec)


def test_ops_normalize_pii_dedup():
    assert ops.normalize_text("\ufeffa\r\nb\rc") == "a\nb\nc"
    masked, n = ops.mask_pii("a@b.com 13800138000")
    assert "[EMAIL]" in masked and "[PHONE]" in masked and n == 2
    stats = ops.TransformStats()
    out = ops.apply_line_ops(["x", "x", "y"], {"dedup"}, structured=False, stats=stats)
    assert out == ["x", "y"] and stats.dedup_removed == 1


def test_split_cursor_continues_across_files():
    prefix = "datasets/t/2/v1/"
    out = "datasets/t/2/v2/"
    body = b''.join(b'{"a":%d}\n' % i for i in range(10))
    storage = FakeStorage({prefix + "a.jsonl": body, prefix + "b.jsonl": body})
    connector = FakeConnector()
    handler = DatasetTransformHandler(connector, _settings(), storage)
    spec = {
        "datasetId": 2, "version": 1,
        "storagePrefix": "s3://maas-datasets/" + prefix,
        "outputPrefix": "s3://maas-datasets/" + out,
        "operations": [{"type": "split", "ratios": {"train": 0.6, "val": 0.2, "test": 0.2}}],
    }
    asyncio.run(handler._run_pipeline(FakeCtx("2", spec), _spec(spec)))
    report = json.loads(storage.puts[out + "_transform/2/report.json"])
    assert set(report["splits"]) == {"train", "val", "test"}
    manifest = json.loads(storage.puts[out + "manifest.json"])
    assert set(manifest["splits"]) == {"train", "val", "test"}


def test_copy_files_for_manual_recipe():
    prefix = "datasets/t/13/v1/"
    out = "datasets/t/13/v2/"
    storage = FakeStorage({
        prefix + "train/a.jsonl": b'{"v":1}\n{"v":2}\n',
        prefix + "test/b.jsonl": b'{"v":3}\n',
    })
    handler = DatasetTransformHandler(FakeConnector(), _settings(), storage)
    spec = {
        "datasetId": 13, "version": 1,
        "storagePrefix": "s3://maas-datasets/" + prefix,
        "outputPrefix": "s3://maas-datasets/" + out,
        "operations": [{"type": "copy-files",
                        "files": {"train": ["train/a.jsonl"], "test": ["test/b.jsonl"]}}],
    }
    asyncio.run(handler._run_pipeline(FakeCtx("14", spec), _spec(spec)))
    manifest = json.loads(storage.puts[out + "manifest.json"])
    assert out + "data/train/train/a.jsonl" in storage.objects
    assert out + "data/test/test/b.jsonl" in storage.objects
    assert manifest["splits"]["train"]["rowCount"] == 2
    assert manifest["splits"]["test"]["rowCount"] == 1


def test_csv_row_leakage_detected_in_copy_splits():
    prefix = "datasets/t/12/v1/"
    out = "datasets/t/12/v2/"
    body = b"a,b\n1,2\n"
    storage = FakeStorage({
        prefix + "train/a.csv": body,
        prefix + "test/b.csv": body,
    })
    handler = DatasetTransformHandler(FakeConnector(), _settings(), storage)
    spec = {
        "datasetId": 12, "version": 1,
        "storagePrefix": "s3://maas-datasets/" + prefix,
        "outputPrefix": "s3://maas-datasets/" + out,
        "operations": [{"type": "copy-splits",
                        "directories": {"train": "train", "test": "test"}}],
    }
    asyncio.run(handler._run_pipeline(FakeCtx("13", spec), _spec(spec)))
    manifest = json.loads(storage.puts[out + "manifest.json"])
    assert manifest["leakage"]["rowCount"] == 1


def test_jsonl_row_leakage_detected():
    prefix = "datasets/t/10/v1/"
    out = "datasets/t/10/v2/"
    body = b'{"v":1}\n{"v":1}\n'
    storage = FakeStorage({prefix + "data.jsonl": body})
    handler = DatasetTransformHandler(FakeConnector(), _settings(), storage)
    spec = {
        "datasetId": 10, "version": 1,
        "storagePrefix": "s3://maas-datasets/" + prefix,
        "outputPrefix": "s3://maas-datasets/" + out,
        "operations": [{"type": "split", "ratios": {"train": 0.5, "test": 0.5}}],
    }
    asyncio.run(handler._run_pipeline(FakeCtx("11", spec), _spec(spec)))
    manifest = json.loads(storage.puts[out + "manifest.json"])
    assert manifest["leakage"]["rowCount"] == 1


def test_copy_directories_for_subset_recipe():
    prefix = "datasets/t/9/v1/"
    out = "datasets/t/9/v2/"
    storage = FakeStorage({
        prefix + "train/a.jsonl": b'{"v":1}\n{"v":2}\n',
        prefix + "train/img/a.jpg": b"aaa",
        prefix + "test/b.jsonl": b'{"v":3}\n',
    })
    handler = DatasetTransformHandler(FakeConnector(), _settings(), storage)
    spec = {
        "datasetId": 9, "version": 1,
        "storagePrefix": "s3://maas-datasets/" + prefix,
        "outputPrefix": "s3://maas-datasets/" + out,
        "operations": [{"type": "copy-splits",
                        "directories": {"train": "train", "test": "test"}}],
    }
    asyncio.run(handler._run_pipeline(FakeCtx("10", spec), _spec(spec)))
    assert out + "data/train/a.jsonl" in storage.objects
    assert out + "data/train/img/a.jpg" in storage.objects
    assert out + "data/test/b.jsonl" in storage.objects
    manifest = json.loads(storage.puts[out + "manifest.json"])
    assert manifest["splits"]["train"]["rowCount"] == 2
    assert manifest["splits"]["test"]["rowCount"] == 1
    assert [f["rowCount"] for f in manifest["splits"]["train"]["files"]
            if f["path"].endswith(".jpg")] == [0]


def test_split_unused_bucket_drops_rows():
    prefix = "datasets/t/8/v1/"
    out = "datasets/t/8/v2/"
    body = b''.join(b'{"v":%d}\n' % i for i in range(10))
    storage = FakeStorage({prefix + "data.jsonl": body})
    handler = DatasetTransformHandler(FakeConnector(), _settings(), storage)
    spec = {
        "datasetId": 8, "version": 1,
        "storagePrefix": "s3://maas-datasets/" + prefix,
        "outputPrefix": "s3://maas-datasets/" + out,
        "operations": [{"type": "split", "ratios": {"train": 0.5, "__unused": 0.5}}],
    }
    asyncio.run(handler._run_pipeline(FakeCtx("9", spec), _spec(spec)))
    manifest = json.loads(storage.puts[out + "manifest.json"])
    assert set(manifest["splits"]) == {"train"}
    assert manifest["splits"]["train"]["rowCount"] == 5


def test_parquet_row_leakage_detected():
    try:
        import io
        import pyarrow as pa
        import pyarrow.parquet as pq
    except ImportError:
        return
    table = pa.table({"v": [1] * 10})
    buf = io.BytesIO()
    pq.write_table(table, buf)
    prefix = "datasets/t/11/v1/"
    out = "datasets/t/11/v2/"
    storage = FakeStorage({prefix + "a.parquet": buf.getvalue()})
    handler = DatasetTransformHandler(FakeConnector(), _settings(), storage)
    spec = {
        "datasetId": 11, "version": 1,
        "storagePrefix": "s3://maas-datasets/" + prefix,
        "outputPrefix": "s3://maas-datasets/" + out,
        "operations": [{"type": "split", "ratios": {"train": 0.5, "test": 0.5}}],
    }
    asyncio.run(handler._run_pipeline(FakeCtx("12", spec), _spec(spec)))
    manifest = json.loads(storage.puts[out + "manifest.json"])
    assert manifest["leakage"]["rowCount"] > 0


def test_media_split_copies_files_and_references_without_split():
    prefix = "datasets/t/5/v1/"
    out = "datasets/t/5/v2/"
    storage = FakeStorage({
        prefix + "img/a.jpg": b"aaa",
        prefix + "img/b.jpg": b"bbb",
        prefix + "img/c.jpg": b"ccc",
    })
    handler = DatasetTransformHandler(FakeConnector(), _settings(), storage)
    spec = {
        "datasetId": 5, "version": 1,
        "storagePrefix": "s3://maas-datasets/" + prefix,
        "outputPrefix": "s3://maas-datasets/" + out,
        "operations": [{"type": "split", "ratios": {"train": 0.5, "test": 0.5}}],
    }
    asyncio.run(handler._run_pipeline(FakeCtx("5", spec), _spec(spec)))
    manifest = json.loads(storage.puts[out + "manifest.json"])
    assert set(manifest["splits"]) == {"train", "test"}
    assert sum(s["rowCount"] for s in manifest["splits"].values()) == 3
    assert any(k.startswith(out + "data/train/img/") for k in storage.objects)
    assert any(k.startswith(out + "data/test/img/") for k in storage.objects)

    storage2 = FakeStorage({prefix + "img/a.jpg": b"aaa"})
    handler2 = DatasetTransformHandler(FakeConnector(), _settings(), storage2)
    spec2 = {
        "datasetId": 5, "version": 1,
        "storagePrefix": "s3://maas-datasets/" + prefix,
        "outputPrefix": "s3://maas-datasets/" + out,
        "operations": [{"type": "normalize"}],
    }
    asyncio.run(handler2._run_pipeline(FakeCtx("6", spec2), _spec(spec2)))
    ref = json.loads(storage2.puts[out + "manifest.json"])["files"][0]
    assert ref["reference"] is True and ref["path"] == "img/a.jpg"
    assert out + "img/a.jpg" not in storage2.puts


def test_mixed_jsonl_media_split_aligns_references():
    prefix = "datasets/t/6/v1/"
    out = "datasets/t/6/v2/"
    storage = FakeStorage({
        prefix + "manifest.jsonl": b'{"image":"img/a.jpg","text":"x"}\n'
                                  b'{"image":"img/b.jpg","text":"y"}\n',
        prefix + "img/a.jpg": b"aaa",
        prefix + "img/b.jpg": b"bbb",
    })
    handler = DatasetTransformHandler(FakeConnector(), _settings(), storage)
    spec = {
        "datasetId": 6, "version": 1,
        "storagePrefix": "s3://maas-datasets/" + prefix,
        "outputPrefix": "s3://maas-datasets/" + out,
        "operations": [{"type": "split", "ratios": {"train": 0.5, "test": 0.5}}],
    }
    asyncio.run(handler._run_pipeline(FakeCtx("7", spec), _spec(spec)))
    manifest = json.loads(storage.puts[out + "manifest.json"])
    assert out + "data/train/img/a.jpg" in storage.objects
    assert out + "data/test/img/b.jpg" in storage.objects
    assert out + "data/train/img/b.jpg" not in storage.objects
    assert manifest["splits"]["train"]["rowCount"] == 1
    assert manifest["splits"]["test"]["rowCount"] == 1
    assert all(f["rowCount"] == 0 for s in manifest["splits"].values()
               for f in s["files"] if f["path"].endswith(".jpg"))


def test_mixed_csv_media_split_rejected():
    prefix = "datasets/t/7/v1/"
    storage = FakeStorage({
        prefix + "data.csv": b"image,text\na.jpg,x\n",
        prefix + "img/a.jpg": b"aaa",
    })
    handler = DatasetTransformHandler(FakeConnector(), _settings(), storage)
    spec = {
        "datasetId": 7, "version": 1,
        "storagePrefix": "s3://maas-datasets/" + prefix,
        "outputPrefix": "s3://maas-datasets/datasets/t/7/v2/",
        "operations": [{"type": "split", "ratios": {"train": 0.8, "test": 0.2}}],
    }
    try:
        asyncio.run(handler._run_pipeline(FakeCtx("8", spec), _spec(spec)))
    except RuntimeTaskError as ex:
        assert "混合" in ex.message
    else:
        raise AssertionError("mixed csv split should be rejected")


def test_parquet_split():
    try:
        import io
        import pyarrow as pa
        import pyarrow.parquet as pq
    except ImportError:
        return
    table = pa.table({"v": list(range(10))})
    buf = io.BytesIO()
    pq.write_table(table, buf)
    prefix = "datasets/t/4/v1/"
    out = "datasets/t/4/v2/"
    storage = FakeStorage({prefix + "a.parquet": buf.getvalue()})
    connector = FakeConnector()
    handler = DatasetTransformHandler(connector, _settings(), storage)
    spec = {
        "datasetId": 4, "version": 1,
        "storagePrefix": "s3://maas-datasets/" + prefix,
        "outputPrefix": "s3://maas-datasets/" + out,
        "operations": [{"type": "split", "ratios": {"train": 0.6, "val": 0.2, "test": 0.2}}],
    }
    asyncio.run(handler._run_pipeline(FakeCtx("4", spec), _spec(spec)))
    manifest = json.loads(storage.puts[out + "manifest.json"])
    assert set(manifest["splits"]) == {"train", "val", "test"}
    assert sum(s["rowCount"] for s in manifest["splits"].values()) == 10
    assert all(s["rowCount"] == sum(f["rowCount"] for f in s["files"])
               for s in manifest["splits"].values())


def test_split_preserves_relative_paths_and_clears_stale():
    prefix = "datasets/t/3/v1/"
    out = "datasets/t/3/v2/"
    storage = FakeStorage({
        prefix + "a/x.jsonl": b'{"v":1}\n',
        prefix + "b/x.jsonl": b'{"v":2}\n',
        out + "data/train/stale.jsonl": b'{"stale":1}\n',
    })
    connector = FakeConnector()
    handler = DatasetTransformHandler(connector, _settings(), storage)
    spec = {
        "datasetId": 3, "version": 1,
        "storagePrefix": "s3://maas-datasets/" + prefix,
        "outputPrefix": "s3://maas-datasets/" + out,
        "operations": [{"type": "split", "ratios": {"train": 0.5, "test": 0.5}}],
    }
    asyncio.run(handler._run_pipeline(FakeCtx("3", spec), _spec(spec)))
    assert out + "data/train/stale.jsonl" not in storage.objects
    assert out + "data/train/a/x.jsonl" in storage.objects
    assert out + "data/test/b/x.jsonl" in storage.objects


def test_stale_scan_sidecar_ignored():
    assert ops.is_system_file("_scan/report.json")
    assert ops.is_system_file("data/train/_scan_report.json")
    assert ops.is_system_file("public.jsonl_scan/1/_scan_report.json")
    assert ops.is_system_file("manifest.json")
    assert not ops.is_system_file("manifest.jsonl")
    assert not ops.is_system_file("data/train/public.jsonl")


def test_ops_convert():
    lines = ['{"a":1,"b":2}', '{"a":3}']
    csv_lines, fmt = ops.convert(lines, "jsonl", "csv")
    assert fmt == "csv" and csv_lines[0] == "a,b"
    back, fmt2 = ops.convert(csv_lines, "csv", "jsonl")
    assert fmt2 == "jsonl" and json.loads(back[0])["a"] == "1"


def test_pipeline_dedup_pii_split():
    prefix = "datasets/t/1/v1/"
    out = "datasets/t/1/v2/"
    body = b'{"a":"x@y.com"}\n{"a":"x@y.com"}\n{"a":"z"}\n'
    storage = FakeStorage({prefix + "data.jsonl": body})
    connector = FakeConnector()
    handler = DatasetTransformHandler(connector, _settings(), storage)
    spec = {
        "datasetId": 1, "version": 1,
        "storagePrefix": "s3://maas-datasets/" + prefix,
        "outputPrefix": "s3://maas-datasets/" + out,
        "operations": [{"type": "normalize"}, {"type": "pii"}, {"type": "dedup"},
                       {"type": "split", "ratios": {"train": 0.5, "test": 0.5}}],
    }
    asyncio.run(handler._run_pipeline(FakeCtx("1", spec), _spec(spec)))
    report = json.loads(storage.puts[out + "_transform/1/report.json"])
    assert report["dedupRemoved"] == 1
    assert report["piiMasked"] >= 2
    assert out + "_manifest.json" in storage.puts
    assert out + "manifest.json" in storage.puts
    assert any(k.startswith(out + "data/train/") for k in storage.puts)
    manifest = json.loads(storage.puts[out + "manifest.json"])
    assert manifest["dataRoot"] == "data/"
    assert manifest["manifestChecksumAlgorithm"] == "sha256-files-v1"
    assert manifest["manifestChecksum"]
    assert all("rowCount" in f for s in manifest["splits"].values() for f in s["files"])
    assert set(manifest["splits"]) == {"train", "test"}
    assert isinstance(report["splits"], dict) and sum(report["splits"].values()) == 2
