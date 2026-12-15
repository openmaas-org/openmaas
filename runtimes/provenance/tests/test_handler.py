# AI-MaaS - AI Model as a Service Platform
# Copyright (c) 2026 清如许 <solomonxu@163.com>
# SPDX-License-Identifier: Apache-2.0

"""provenance sidecar 处理逻辑测试（不依赖 provenancekit/torch）。"""

from __future__ import annotations

import json
import types
from pathlib import Path

import minio

from provenance_service import handler as h
from provenance_service.settings import ProvenanceSettings


def _settings(**kw) -> ProvenanceSettings:
    return ProvenanceSettings(port=0, work_dir=Path("/tmp/opencode/prov-work"),
                              cache_dir="/tmp/opencode/prov-cache", **kw)


class _FakeMinio:
    def __init__(self, endpoint, access_key=None, secret_key=None, secure=False, **kw):
        self._prefix = None

    def list_objects(self, bucket, prefix=None, recursive=True):
        self._prefix = prefix
        return [
            types.SimpleNamespace(object_name=prefix + "config.json", size=100),
            types.SimpleNamespace(object_name=prefix + "model.safetensors", size=200),
            types.SimpleNamespace(object_name=prefix + "_manifest.json", size=10),
        ]

    def fget_object(self, bucket, name, dest):
        Path(dest).parent.mkdir(parents=True, exist_ok=True)
        Path(dest).write_bytes(b"x")


CLI_JSON = {
    "matches": [
        {"model_id": "gpt2", "family_id": "openai--gpt2", "family_name": "GPT-2",
         "match_type": "mfi_only", "provenance_decision": "Confirmed Match",
         "scores": {"pipeline_score": 1.0, "identity_score": None, "tokenizer_score": 0.9}},
        {"model_id": "distilgpt2", "family_name": "GPT-2", "provenance_decision": "High-Confidence Match"},
    ],
    "elapsed_ms": 123,
}


def test_capabilities():
    caps = h.ProvenanceHandler(_settings()).capabilities()
    assert "enabled" in caps and "tools" in caps


def test_scan_skipped_when_disabled():
    out = h.ProvenanceHandler(_settings(enabled=False)).scan({"storagePrefix": "s3://b/p/"})
    assert out["status"] == "skipped"


def test_scan_unavailable_without_cli(monkeypatch):
    monkeypatch.setattr(h.shutil, "which", lambda _c: None)
    out = h.ProvenanceHandler(_settings()).scan({"storagePrefix": "s3://b/p/"})
    assert out["status"] == "unavailable"


def test_scan_ok(monkeypatch):
    monkeypatch.setattr(h.shutil, "which", lambda _c: "/usr/bin/provenancekit")
    monkeypatch.setattr(minio, "Minio", _FakeMinio)
    monkeypatch.setattr(h.subprocess, "run",
                        lambda *a, **kw: types.SimpleNamespace(returncode=0, stdout=json.dumps(CLI_JSON), stderr=""))
    out = h.ProvenanceHandler(_settings()).scan({"storagePrefix": "s3://b/base/", "mode": "metadata"})
    assert out["status"] == "ok"
    assert out["result"]["family"] == "GPT-2"
    assert out["result"]["pipelineScore"] == 1.0
    assert len(out["result"]["topK"]) == 2


def test_scan_cli_failure_degrades(monkeypatch):
    monkeypatch.setattr(h.shutil, "which", lambda _c: "/usr/bin/provenancekit")
    monkeypatch.setattr(minio, "Minio", _FakeMinio)
    monkeypatch.setattr(h.subprocess, "run",
                        lambda *a, **kw: types.SimpleNamespace(returncode=2, stdout="", stderr="boom"))
    out = h.ProvenanceHandler(_settings()).scan({"storagePrefix": "s3://b/base/"})
    assert out["status"] == "unavailable"
    assert "boom" in out["error"]


def test_summary_shapes():
    s = h._summary(CLI_JSON)
    assert s["family"] == "GPT-2"
    assert s["topK"][0]["model"] == "gpt2"
