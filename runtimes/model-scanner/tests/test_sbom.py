# AI-MaaS - AI Model as a Service Platform
# Copyright (c) 2026 清如许 <solomonxu@163.com>
# SPDX-License-Identifier: Apache-2.0

"""SBOM / 溯源与 ClamAV 集成测试。"""

from __future__ import annotations

import types
from pathlib import Path

from model_scanner import malware, sbom
from model_scanner.settings import ScannerSettings
from model_scanner.variants import VariantFiles

MANIFEST = {
    "repoId": "org/model", "revisionResolved": "abc123", "endpoint": "https://hf-mirror.com",
    "totalFiles": 1, "totalBytes": 100,
    "files": [{"path": "config.json", "size": 100, "sha256": "a" * 64, "objectKey": "p/config.json"}],
}


class FakeStorage:
    def __init__(self) -> None:
        self.puts: dict[str, bytes] = {}

    def put_bytes(self, bucket: str, key: str, data: bytes, content_type: str = "application/json") -> str:
        self.puts[key] = data
        return f"s3://{bucket}/{key}"


def _settings(**kw) -> ScannerSettings:
    return ScannerSettings(minio_endpoint="localhost:9000",
                           staging_dir=Path("/tmp/opencode/scanner-test"), **kw)


def test_build_sbom_and_provenance():
    doc = sbom.build_sbom(model_id=1, revision="main", variant_name="default", manifest=MANIFEST)
    assert doc["bomFormat"] == "CycloneDX"
    assert doc["components"][0]["hashes"][0]["alg"] == "SHA-256"
    prov = sbom.build_provenance(model_id=1, revision="main", variant_name="default",
                                 storage_prefix="s3://b/p/", manifest=MANIFEST,
                                 node_id="scanner-1", tool_versions={"onnx": "1.0"})
    assert prov["manifest"]["revisionResolved"] == "abc123"
    assert prov["nodeId"] == "scanner-1"


def test_write_artifacts():
    storage = FakeStorage()
    vf = VariantFiles(variant="default", prefix="p/", root_prefix="p/")
    sbom_uri, prov_uri = sbom.write_artifacts(
        storage, "b", vf, model_id=1, revision="main", manifest=MANIFEST,
        node_id="scanner-1", tool_versions={}, settings=_settings(),
        output_prefix="p/_scan/1/variants/default/")
    assert sbom_uri.endswith("/sbom.cdx.json")
    assert prov_uri.endswith("/provenance.json")
    assert "p/_scan/1/variants/default/sbom.cdx.json" in storage.puts


def test_clamav_inprocess_found(monkeypatch):
    monkeypatch.setattr(malware.shutil, "which", lambda _b: "/usr/bin/clamscan")

    def fake_run(cmd, **kw):  # noqa: ANN001
        return types.SimpleNamespace(stdout="/tmp/x.bin: Eicar-Test-Signature FOUND", returncode=1)

    monkeypatch.setattr(malware.subprocess, "run", fake_run)
    result, sandboxed = malware._clamav_scan(
        Path("/tmp/x.bin"), _settings(clamav_enabled=True, clamav_mode="inprocess"))
    assert result is not None and result.tool == "clamav"
    assert not sandboxed
    assert any(f.severity == "high" for f in result.findings)


class _FakeSock:
    def __init__(self, *a, **k): self.buf = b"stream: OK\x00"
    def __enter__(self): return self
    def __exit__(self, *a): return False
    def settimeout(self, *a): pass
    def connect(self, *a): pass
    def sendall(self, *a): pass
    def recv(self, *a):
        data, self.buf = self.buf, b""
        return data


def test_clamav_clamd_sandboxed(monkeypatch):
    monkeypatch.setattr(malware.os.path, "exists", lambda _p: True)
    monkeypatch.setattr(malware.socket, "socket", _FakeSock)
    (Path("/tmp/x.bin")).write_bytes(b"data")
    result, sandboxed = malware._clamav_scan(
        Path("/tmp/x.bin"), _settings(clamav_enabled=True, clamav_mode="clamd"))
    assert sandboxed
    assert result is not None and result.version == "clamd"


def test_clamd_unavailable_degrades(monkeypatch):
    monkeypatch.setattr(malware.shutil, "which", lambda b: None)
    result, sandboxed = malware._clamav_scan(
        Path("/tmp/x.bin"), _settings(clamav_enabled=True, clamav_mode="clamd"))
    assert result is None and not sandboxed


def test_clamav_disabled(monkeypatch):
    monkeypatch.setattr(malware.shutil, "which", lambda _b: "/usr/bin/clamscan")
    result, sandboxed = malware._clamav_scan(
        Path("/tmp/x.bin"), _settings(clamav_enabled=False))
    assert result is None and not sandboxed


def test_capabilities_reports_sandbox(monkeypatch):
    from model_scanner import capabilities

    monkeypatch.setattr(capabilities.shutil, "which", lambda _b: "/usr/bin/clamdscan")
    monkeypatch.setattr(capabilities.os.path, "exists", lambda _p: True)
    caps = capabilities.detect(_settings(clamav_enabled=True, clamav_mode="clamd"))
    assert caps["sandbox"] is True
    assert caps["tools"]["sandbox"] == "clamd"
