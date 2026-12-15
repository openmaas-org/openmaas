# AI-MaaS - AI Model as a Service Platform
# Copyright (c) 2026 清如许 <solomonxu@163.com>
# SPDX-License-Identifier: Apache-2.0

"""数据集扫描：分组、报告 schema、端到端处理测试。"""

from __future__ import annotations

import asyncio
import json
from pathlib import Path

import pytest
from jsonschema import Draft202012Validator

from dataset_scanner import groups as gp
from dataset_scanner.handler import DatasetScanHandler
from dataset_scanner.settings import DatasetScannerSettings

SCHEMA_PATH = (Path(__file__).resolve().parents[3]
               / "docs/protocol/runtime/dataset-asset.schema.json")


class FakeStorage:
    """内存对象存储，模拟 MinioStorage 读取接口。"""

    def __init__(self, objects: dict[str, bytes]) -> None:
        self.objects = objects
        self.puts: dict[str, bytes] = {}

    def list_objects(self, bucket: str, prefix: str) -> list[str]:
        return sorted(k for k in self.objects if k.startswith(prefix))

    def get_bytes(self, bucket: str, key: str, offset: int = 0,
                  length: int | None = None) -> bytes:
        data = self.objects[key]
        return data[offset: offset + length if length is not None else None]

    def get_json(self, bucket: str, key: str):
        try:
            return json.loads(self.objects[key])
        except Exception:  # noqa: BLE001
            return None

    def object_size(self, bucket: str, key: str) -> int:
        return len(self.objects[key])

    def put_bytes(self, bucket: str, key: str, data: bytes, content_type: str = "application/json") -> str:
        self.puts[key] = data
        self.objects[key] = data
        return f"s3://{bucket}/{key}"


class FakeConnector:
    """记录上行消息。"""

    def __init__(self) -> None:
        self.acks: list[tuple] = []
        self.progress: list[tuple] = []
        self.results: list[tuple] = []
        self.errors: list[tuple] = []

    async def report_ack(self, task_id, accepted, reason=None):
        self.acks.append((task_id, accepted, reason))

    async def report_progress(self, task_id, phase, progress, **kwargs):
        self.progress.append((task_id, phase, progress))

    async def report_result(self, task_id, status, **kwargs):
        self.results.append((task_id, status, kwargs))

    async def report_error(self, task_id, code, message, detail=None):
        self.errors.append((task_id, code, message, detail))


class FakeCtx:
    def __init__(self, task_id: str, spec: dict, timeout: float = 30.0) -> None:
        self.task_id = task_id
        self.spec = spec
        self.timeout_seconds = timeout


def _settings(**kw) -> DatasetScannerSettings:
    return DatasetScannerSettings(minio_endpoint="localhost:9000", tenant_id=0, **kw)


def _spec(spec: dict):
    from maas_runtime.protocol import WsPayloads

    return WsPayloads.DatasetScanSpec.model_validate(spec)


def test_identify_groups_splits_and_files():
    keys = ["p/train/a.jsonl", "p/train/b.jsonl", "p/val/a.jsonl",
            "p/_manifest.json", "p/README.md", "p/misc/x.csv"]
    gs = gp.identify_groups("p/", keys)
    by = {g.name: g for g in gs}
    assert by["train"].kind == "split" and len(by["train"].files) == 2
    assert by["val"].kind == "split"
    assert by["misc"].kind == "file"
    assert "_manifest.json" not in [f for g in gs for f in g.files]


def test_legacy_scan_sidecar_ignored():
    keys = ["p/public.jsonl", "p/public.jsonl_scan/1/_scan_report.json",
            "p/data/train/_scan_report.json"]
    gs = gp.identify_groups("p/", keys)
    files = [f for g in gs for f in g.files]
    assert files == ["public.jsonl"]
    assert gp.is_system_file("manifest.json")
    assert not gp.is_system_file("manifest.jsonl")


def test_identify_groups_training_layout_and_manifest():
    keys = ["p/data/train/a.jsonl", "p/data/val/a.jsonl", "p/data/test/a.jsonl",
            "p/manifest.json", "p/_manifest.json"]
    gs = gp.identify_groups("p/", keys)
    by = {g.name: g for g in gs}
    assert by["train"].kind == "split" and by["train"].files == ["data/train/a.jsonl"]
    assert by["val"].kind == "split" and by["test"].kind == "split"
    assert "manifest.json" not in [f for g in gs for f in g.files]


def test_pipeline_report_conforms_to_schema():
    prefix = "datasets/t/1/v1/"
    train = b'{"a":1}\n{"a":2}\n'
    val = b'{"a":3}\n'
    storage = FakeStorage({
        prefix + "train/data.jsonl": train,
        prefix + "val/data.jsonl": val,
        prefix + "README.md": b"---\nlicense: apache-2.0\n---\n",
        prefix + "_manifest.json": json.dumps([
            {"path": "train/data.jsonl", "size": len(train), "sha256": None},
            {"path": "val/data.jsonl", "size": len(val), "sha256": None},
        ]).encode(),
    })
    connector = FakeConnector()
    handler = DatasetScanHandler(connector, _settings(), storage)
    spec = {"datasetId": 1, "version": 1, "storagePrefix": "s3://maas-datasets/" + prefix}
    asyncio.run(handler._run_pipeline(FakeCtx("100", spec), _spec(spec)))
    report_uri = prefix + "_scan/100/_scan_report.json"
    assert report_uri in storage.puts
    report = json.loads(storage.puts[report_uri])
    assert report["status"] == "ready"
    assert report["stats"]["totalRows"] == 3
    assert {g["name"] for g in report["groups"]} == {"train", "val"}
    validator = Draft202012Validator(json.loads(SCHEMA_PATH.read_text(encoding="utf-8")))
    errors = sorted(validator.iter_errors(report), key=lambda e: list(e.path))
    assert not errors, "\n".join(f"{list(e.path)}: {e.message}" for e in errors)


def test_size_mismatch_marks_failed():
    prefix = "datasets/t/1/v1/"
    storage = FakeStorage({
        prefix + "train/data.jsonl": b'{"a":1}\n',
        prefix + "_manifest.json": json.dumps([
            {"path": "train/data.jsonl", "size": 999},
        ]).encode(),
    })
    connector = FakeConnector()
    handler = DatasetScanHandler(connector, _settings(), storage)
    spec = {"datasetId": 1, "version": 1, "storagePrefix": "s3://maas-datasets/" + prefix}
    asyncio.run(handler._run_pipeline(FakeCtx("101", spec), _spec(spec)))
    report = json.loads(storage.puts[prefix + "_scan/101/_scan_report.json"])
    assert report["status"] == "failed"
    assert report["disposition"] == "block"


def test_sample_validation_and_dedup():
    prefix = "datasets/t/1/v1/"
    # 3 行，其中第 3 行与第 1 行完全相同（精确去重）；第 2 行缺 a 字段
    body = b'{"a":1,"b":2}\n{"b":3}\n{"a":1,"b":2}\n'
    storage = FakeStorage({
        prefix + "train/data.jsonl": body,
        prefix + "_manifest.json": json.dumps([
            {"path": "train/data.jsonl", "size": len(body), "sha256": None}]).encode(),
    })
    connector = FakeConnector()
    handler = DatasetScanHandler(connector, _settings(), storage)
    spec = {"datasetId": 1, "version": 1, "storagePrefix": "s3://maas-datasets/" + prefix}
    asyncio.run(handler._run_pipeline(FakeCtx("200", spec), _spec(spec)))
    report = json.loads(storage.puts[prefix + "_scan/200/_scan_report.json"])
    assert report["dedup"]["examined"] == 3
    assert report["dedup"]["duplicates"] == 1
    assert report["dedup"]["unique"] == 2
    g = report["groups"][0]
    assert g["stats"]["duplicates"] == 1
    assert g["validation"]["missing"] >= 1


def test_media_group_counts_files():
    prefix = "datasets/t/1/v1/"
    storage = FakeStorage({
        prefix + "images/a.jpg": b"\xff\xd8\xff",
        prefix + "images/b.png": b"\x89PNG",
        prefix + "_manifest.json": json.dumps([
            {"path": "images/a.jpg", "size": 3}, {"path": "images/b.png", "size": 4}]).encode(),
    })
    connector = FakeConnector()
    handler = DatasetScanHandler(connector, _settings(), storage)
    spec = {"datasetId": 1, "version": 1, "storagePrefix": "s3://maas-datasets/" + prefix}
    asyncio.run(handler._run_pipeline(FakeCtx("300", spec), _spec(spec)))
    report = json.loads(storage.puts[prefix + "_scan/300/_scan_report.json"])
    g = [x for x in report["groups"] if x["name"] == "images"][0]
    assert g["stats"]["rows"] == 2
