# AI-MaaS - AI Model as a Service Platform
# Copyright (c) 2026 清如许 <solomonxu@163.com>
# SPDX-License-Identifier: Apache-2.0

"""校验、元数据、报告 schema 与端到端处理测试。"""

from __future__ import annotations

import asyncio
import json
import struct
import sys
import types
from pathlib import Path

import pytest
from jsonschema import Draft202012Validator

from model_scanner import metadata as md
from model_scanner import verify as vf
from model_scanner.handler import AssetScanHandler
from model_scanner.report import build_variant_report, overall_status
from model_scanner.settings import ScannerSettings
from model_scanner.variants import VariantFiles


@pytest.fixture(autouse=True)
def _isolate_subprocesses(monkeypatch):
    """测试隔离：恶意/ONNX 扫描不使用真实子进程。"""
    from model_scanner import malware as _m
    from model_scanner import verify as _v

    def _fake_probe(path, _settings):
        data = Path(path).read_bytes()
        return [_m.ScannerResult("builtin", None, _m.scan_bytes(data, Path(path).name))]

    monkeypatch.setattr(_m, "_run_malware_probe", _fake_probe)
    monkeypatch.setattr(_m, "_clamav_scan", lambda _p, _s: (None, False))

SCHEMA_PATH = (Path(__file__).resolve().parents[3]
               / "docs/protocol/runtime/model-asset.schema.json")


def _scan_report(storage, prefix: str) -> dict:
    """读取新路径下的聚合扫描报告。"""
    key = sorted(k for k in storage.puts if k.startswith(prefix + "_scan/")
                 and k.endswith("/_scan_report.json"))[-1]
    return json.loads(storage.puts[key])


def _scan_artifact(storage, prefix: str, name: str) -> dict:
    """读取新路径下的扫描侧车（变体 report/sbom/provenance）。"""
    key = sorted(k for k in storage.puts if k.startswith(prefix + "_scan/")
                 and k.endswith("/" + name))[-1]
    return json.loads(storage.puts[key])


class FakeStorage:
    """内存对象存储，模拟 MinioStorage 的读取接口。"""

    def __init__(self, objects: dict[str, bytes]) -> None:
        self.objects = objects
        self.puts: dict[str, bytes] = {}

    def list_objects(self, bucket: str, prefix: str) -> list[str]:
        return sorted(k for k in self.objects if k.startswith(prefix))

    def object_size(self, bucket: str, key: str) -> int:
        return len(self.objects[key])

    def download(self, bucket: str, key: str, dest) -> None:
        Path(dest).parent.mkdir(parents=True, exist_ok=True)
        Path(dest).write_bytes(self.objects[key])

    def get_bytes(self, bucket: str, key: str, offset: int = 0,
                  length: int | None = None) -> bytes:
        data = self.objects[key]
        return data[offset: offset + length if length is not None else None]

    def get_json(self, bucket: str, key: str) -> dict | None:
        try:
            return json.loads(self.objects[key])
        except Exception:  # noqa: BLE001
            return None

    def stat(self, bucket: str, key: str):
        if key not in self.objects:
            raise FileNotFoundError(key)
        import types as _t
        return _t.SimpleNamespace(size=len(self.objects[key]))

    def put_bytes(self, bucket: str, key: str, data: bytes,
                  content_type: str = "application/json") -> str:
        self.puts[key] = data
        self.objects[key] = data
        return f"s3://{bucket}/{key}"

    def object_size(self, bucket: str, key: str) -> int:
        return len(self.objects[key])

    def download(self, bucket: str, key: str, dest) -> None:
        dest.write_bytes(self.objects[key])

    def remove(self, bucket: str, key: str) -> None:
        self.objects.pop(key, None)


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


def _settings(**kw) -> ScannerSettings:
    return ScannerSettings(minio_endpoint="localhost:9000", tenant_id=0, **kw)


def _gguf_bytes(version: int = 3, tensors: int = 7, kv: int = 5) -> bytes:
    return b"GGUF" + struct.pack("<IQQ", version, tensors, kv) + b"\x00" * 8


def test_verify_index_missing_shard():
    objs = {"p/model.safetensors.index.json": json.dumps(
        {"weight_map": {"a": "model-00001-of-00002.safetensors",
                        "b": "model-00002-of-00002.safetensors"}}).encode()}
    storage = FakeStorage(objs)
    vf_obj = VariantFiles(variant="default", prefix="p/", root_prefix="p/",
                          files=["model-00001-of-00002.safetensors"],
                          weights=["model-00001-of-00002.safetensors"],
                          shared=["model.safetensors.index.json"])
    checks, statuses = vf.verify_variant(storage, "b", vf_obj, _settings())
    assert statuses.get("model-00002-of-00002.safetensors") == "missing"
    assert any(c.kind == "index" and not c.ok for c in checks)


def test_verify_gguf_header():
    storage = FakeStorage({"p/v/model.gguf": _gguf_bytes(version=3, tensors=12, kv=4)})
    vf_obj = VariantFiles(variant="v", prefix="p/v/", root_prefix="p/",
                          files=["model.gguf"], weights=["model.gguf"])
    checks, _ = vf.verify_variant(storage, "b", vf_obj, _settings())
    gguf = [c for c in checks if c.kind == "gguf"]
    assert gguf and gguf[0].ok
    assert "tensors=12" in gguf[0].detail


def test_extract_metadata_config():
    storage = FakeStorage({"p/config.json": json.dumps({
        "architectures": ["LlamaForCausalLM"], "hidden_size": 4096,
        "num_hidden_layers": 32, "num_attention_heads": 32, "vocab_size": 32000,
        "max_position_embeddings": 8192, "torch_dtype": "bfloat16"}).encode()})
    vf_obj = VariantFiles(variant="default", prefix="p/", root_prefix="p/")
    arch, quant, _ = md.extract_metadata(storage, "b", vf_obj, _settings())
    assert arch["arch"] == "LlamaForCausalLM"
    assert arch["hiddenSize"] == 4096 and arch["layers"] == 32
    assert quant["precision"] == "bfloat16"


def test_extract_license_readme_front_matter():
    storage = FakeStorage({"p/README.md": b"---\nlicense: apache-2.0\n---\n# m\n"})
    vf_obj = VariantFiles(variant="default", prefix="p/", root_prefix="p/")
    lic = md.extract_license(storage, "b", vf_obj, _settings())
    assert lic["status"] == "pass" and lic["matchType"] == "apache"
    assert lic["source"] == "readme"


def test_extract_license_absent_warns():
    vf_obj = VariantFiles(variant="default", prefix="p/", root_prefix="p/")
    lic = md.extract_license(FakeStorage({}), "b", vf_obj, _settings())
    assert lic["status"] == "warn" and lic["matchType"] == "unknown"


def test_extract_license_from_config():
    storage = FakeStorage({"p/config.json": json.dumps({"license": "apache-2.0"}).encode()})
    vf_obj = VariantFiles(variant="default", prefix="p/", root_prefix="p/")
    lic = md.extract_license(storage, "b", vf_obj, _settings())
    assert lic["status"] == "pass" and lic["source"] == "config"
    assert lic["matchType"] == "apache"


@pytest.mark.skipif(not SCHEMA_PATH.is_file(), reason="schema not found")
def test_variant_report_conforms_to_schema():
    storage = FakeStorage({"p/model.safetensors": b"x" * 10})
    vf_obj = VariantFiles(variant="default", prefix="p/", root_prefix="p/",
                          files=["model.safetensors"], weights=["model.safetensors"])
    checks, statuses = vf.verify_variant(storage, "b", vf_obj, _settings())
    report = build_variant_report(
        tenant_id=0, model_id=1, revision="main", vf=vf_obj,
        storage_prefix="s3://b/p/", status="ready",
        disposition="allow", checks=checks, statuses=statuses,
        hashes={"model.safetensors": None}, sizes={"model.safetensors": 10},
        architecture={}, quantization={},
        license_info={"declared": "apache-2.0", "matchType": "apache", "status": "pass",
                      "evidence": "apache-2.0", "source": "readme"},
        compatibility={"engines": ["transformers"], "minVramMb": None, "cudaVersion": None,
                       "cpuOk": True, "macOk": False, "notes": None},
        attempts=1, duration_ms=5)
    validator = Draft202012Validator(json.loads(SCHEMA_PATH.read_text(encoding="utf-8")))
    errors = sorted(validator.iter_errors(report), key=lambda e: e.path)
    assert not errors, "\n".join(f"{list(e.path)}: {e.message}" for e in errors)


def test_handler_pipeline_uploads_reports():
    prefix = "base-models/t/1/main/"
    storage = FakeStorage({
        prefix + "config.json": json.dumps({"model_type": "gpt2"}).encode(),
        prefix + "model.safetensors": b"w" * 32,
        prefix + "model.safetensors.part": b"tmp",
        prefix + "README.md": b"---\nlicense: mit\n---\n",
    })
    connector = FakeConnector()
    handler = AssetScanHandler(connector, _settings(), storage)
    spec = {"baseModelId": 1, "revision": "main",
            "storagePrefix": "s3://maas-models/" + prefix}
    ctx = FakeCtx("100", spec)
    asyncio.run(handler._run_pipeline(ctx, _spec(spec)))
    assert any(k.endswith("_report.json") for k in storage.puts)
    assert any(k.endswith("_scan_report.json") for k in storage.puts)
    agg = _scan_report(storage, prefix)
    assert agg["variants"][0]["variant"] == "default"
    assert agg["variants"][0]["status"] == "ready"
    assert agg["variants"][0]["license"]["status"] == "pass"
    assert agg["cleanedFiles"] == 1
    assert prefix + "model.safetensors.part" not in storage.objects


def test_onnx_degrade_to_structure():
    storage = FakeStorage({"p/m.onnx": b"not-a-real-onnx"})
    vf_obj = VariantFiles(variant="default", prefix="p/", root_prefix="p/",
                          files=["m.onnx"], weights=["m.onnx"])
    checks, _ = vf.verify_variant(storage, "b", vf_obj, _settings(onnx_deep_check=False))
    onnx_checks = [c for c in checks if c.kind == "onnx"]
    assert onnx_checks and onnx_checks[0].tool == "onnx-structure"


def test_scanner_concurrency_semaphore():
    handler = AssetScanHandler(FakeConnector(), _settings(max_concurrency=3), FakeStorage({}))
    assert handler._sem._value == 3


def test_shared_missing_is_non_fatal():
    """config.json 缺失不再导致失败，仅元数据降级（见 scan-robustness-plan）。"""
    prefix = "base-models/t/1/main/"
    storage = FakeStorage({prefix + "model.safetensors": b"w" * 8})
    connector = FakeConnector()
    handler = AssetScanHandler(connector, _settings(), storage)
    spec = {"baseModelId": 1, "revision": "main",
            "storagePrefix": "s3://maas-models/" + prefix}
    asyncio.run(handler._run_pipeline(FakeCtx("101", spec), _spec(spec)))
    agg = _scan_report(storage, prefix)
    v = agg["variants"][0]
    assert v["status"] != "failed"
    assert not any(c["kind"] == "head" for c in v["checks"])


def test_multi_variant_parallel_pipeline():
    prefix = "base-models/t/1/main/"
    storage = FakeStorage({
        prefix + "config.json": json.dumps({"model_type": "gpt2"}).encode(),
        prefix + "model-Q4_K_M.gguf": b"GGUF" + b"\x00" * 20,
        prefix + "model-Q8_0.gguf": b"GGUF" + b"\x00" * 20,
    })
    connector = FakeConnector()
    handler = AssetScanHandler(connector, _settings(variant_concurrency=2), storage)
    spec = {"baseModelId": 1, "revision": "main", "storagePrefix": "s3://maas-models/" + prefix}
    asyncio.run(handler._run_pipeline(FakeCtx("102", spec), _spec(spec)))
    agg = _scan_report(storage, prefix)
    assert {v["variant"] for v in agg["variants"]} == {"q4_k_m", "q8_0"}
    assert all("sbomUri" in v for v in agg["variants"])


def test_provenance_merge_and_degrade(monkeypatch):
    prefix = "base-models/t/1/main/"
    storage = FakeStorage({
        prefix + "config.json": json.dumps({"model_type": "gpt2"}).encode(),
        prefix + "model.safetensors": b"w" * 8,
    })
    connector = FakeConnector()

    class _Resp:
        def __init__(self, doc):
            self._doc = json.dumps(doc).encode()

        def read(self):
            return self._doc

        def __enter__(self):
            return self

        def __exit__(self, *a):
            return False

    import model_scanner.handler as hmod

    class _Url:
        @staticmethod
        def urlopen(req, timeout=None):
            return _Resp({"status": "ok", "mode": "metadata",
                          "result": {"family": "GPT-2", "decision": "Confirmed Match",
                                     "pipelineScore": 1.0, "topK": []}})

    class _Req:
        def __init__(self, url, data=None, headers=None):
            self.url = url

    monkeypatch.setattr(hmod.urllib, "request", types.SimpleNamespace(Request=_Req, urlopen=_Url.urlopen))
    handler = AssetScanHandler(connector,
                               _settings(provenance_kit_enabled=True, provenance_url="http://prov:8097"),
                               storage)
    spec = {"baseModelId": 1, "revision": "main", "storagePrefix": "s3://maas-models/" + prefix}
    asyncio.run(handler._run_pipeline(FakeCtx("103", spec), _spec(spec)))
    agg = _scan_report(storage, prefix)
    assert agg["variants"][0]["provenanceKit"]["family"] == "GPT-2"
    prov = _scan_artifact(storage, prefix, "provenance.json")
    assert prov["provenanceKit"]["decision"] == "Confirmed Match"

    # 降级：urlopen 异常 → unavailable，不影响扫描
    def _boom(req, timeout=None):
        raise RuntimeError("connection refused")

    monkeypatch.setattr(hmod.urllib, "request", types.SimpleNamespace(Request=_Req, urlopen=_boom))
    asyncio.run(handler._run_pipeline(FakeCtx("104", spec), _spec(spec)))
    agg2 = _scan_report(storage, prefix)
    assert agg2["variants"][0]["provenanceKit"]["status"] == "unavailable"


def _spec(spec: dict):
    from maas_runtime.protocol import WsPayloads

    return WsPayloads.AssetScanSpec.model_validate(spec)

def test_gguf_only_without_config_not_failed():
    """纯 GGUF 仓库（无 config.json）应正常产出，不应 failed。"""
    prefix = "base-models/t/1/main/"
    gguf = b"GGUF" + struct.pack("<IQQ", 3, 7, 5) + b"\x00" * 8
    storage = FakeStorage({
        prefix + "model-f16.gguf": gguf,
        prefix + "model-q8_0.gguf": gguf,
    })
    connector = FakeConnector()
    handler = AssetScanHandler(connector, _settings(), storage)
    spec = {"baseModelId": 1, "revision": "main", "storagePrefix": "s3://maas-models/" + prefix}
    asyncio.run(handler._run_pipeline(FakeCtx("201", spec), _spec(spec)))
    agg = _scan_report(storage, prefix)
    assert {v["variant"] for v in agg["variants"]} == {"f16", "q8_0"}
    assert all(v["status"] != "failed" for v in agg["variants"])


def test_variant_local_config_metadata():
    """子目录变体自带 config.json 时元数据可提取（不依赖根 config）。"""
    prefix = "base-models/t/1/main/"
    storage = FakeStorage({
        prefix + "fp16/config.json": json.dumps({"architectures": ["LlamaForCausalLM"]}).encode(),
        prefix + "fp16/model.safetensors": b"w" * 8,
    })
    connector = FakeConnector()
    handler = AssetScanHandler(connector, _settings(), storage)
    spec = {"baseModelId": 1, "revision": "main", "storagePrefix": "s3://maas-models/" + prefix}
    asyncio.run(handler._run_pipeline(FakeCtx("202", spec), _spec(spec)))
    agg = _scan_report(storage, prefix)
    v = agg["variants"][0]
    assert v["variant"] == "fp16"
    assert v["architecture"]["arch"] == "LlamaForCausalLM"
    assert v["status"] != "failed"

def test_bin_pickle_quarantined():
    import pickle as _pickle, os as _os
    prefix = "base-models/t/1/main/"
    storage = FakeStorage({
        prefix + "config.json": json.dumps({"model_type": "gpt2"}).encode(),
        prefix + "pytorch_model.bin": _pickle.dumps(_os.system),
    })
    connector = FakeConnector()
    handler = AssetScanHandler(connector, _settings(), storage)
    spec = {"baseModelId": 1, "revision": "main", "storagePrefix": "s3://maas-models/" + prefix}
    asyncio.run(handler._run_pipeline(FakeCtx("301", spec), _spec(spec)))
    agg = _scan_report(storage, prefix)
    v = agg["variants"][0]
    assert v["status"] == "quarantined"
    assert v["security"]["level"] == "risk"


def _fake_onnx(monkeypatch, check_error: str | None = None, load_error: str | None = None):
    # onnx 仅作 `_deep_onnx` 的能力探测门控；实际校验在受限子进程，替换 _probe_onnx
    mod = types.ModuleType("onnx")
    mod.__version__ = "1.23.2"
    monkeypatch.setitem(sys.modules, "onnx", mod)

    def _probe(_path, _settings):
        if load_error is not None:
            return False, f"RuntimeError: {load_error}", "load", False
        if check_error is not None:
            return False, f"RuntimeError: {check_error}", "check", False
        return True, None, "check", False

    monkeypatch.setattr(vf, "_probe_onnx", _probe)


def _onnx_check(monkeypatch, **kw):
    storage = FakeStorage({"p/m.onnx": b"x" * 32})
    vf_obj = VariantFiles(variant="default", prefix="p/", root_prefix="p/",
                          files=["m.onnx"], weights=["m.onnx"])
    checks, _ = vf.verify_variant(storage, "b", vf_obj, _settings(onnx_deep_check=True, **kw))
    return [c for c in checks if c.kind == "onnx"][0]


def test_onnx_inconclusive_is_warn(monkeypatch):
    """算子/opset 未注册属工具能力限制 → warn（不可判定，不阻断）。"""
    _fake_onnx(monkeypatch,
               check_error="No Op registered for LayerNormalization with domain_version of 14")
    check = _onnx_check(monkeypatch)
    assert check.ok and check.severity == "warn"
    assert check.reason_code == "onnx_checker_inconclusive"


def test_onnx_strict_marks_structural_error(monkeypatch):
    """严格模式：工具能力类报错也判为失败。"""
    _fake_onnx(monkeypatch,
               check_error="No Op registered for LayerNormalization with domain_version of 14")
    check = _onnx_check(monkeypatch, onnx_check_strict=True)
    assert not check.ok and check.severity == "error"
    assert check.reason_code == "onnx_structural_error"


def test_onnx_load_failure_is_structural_error(monkeypatch):
    """模型解析失败/外部数据缺失 → 真实结构错误。"""
    _fake_onnx(monkeypatch, load_error="Invalid protobuf")
    check = _onnx_check(monkeypatch)
    assert not check.ok and check.reason_code == "onnx_load_failed"


def test_overall_status_succeeds_with_failed_variant():
    """任务跑完即 succeeded，个别变体失败不回退整任务。"""
    assert overall_status(["ready", "failed", "ready"]) == "succeeded"
    assert overall_status(["failed"]) == "succeeded"
    assert overall_status([]) == "failed"


def test_variant_exception_isolated_and_reported(monkeypatch):
    """单变体异常不拖垮其它变体：该变体 failed 且含 error，其余继续，任务 succeeded。"""
    prefix = "base-models/t/1/main/"
    storage = FakeStorage({
        prefix + "config.json": json.dumps({"model_type": "gpt2"}).encode(),
        prefix + "alpha/model.safetensors": b"x" * 8,
        prefix + "beta/model.safetensors": b"x" * 8,
    })
    connector = FakeConnector()
    handler = AssetScanHandler(connector, _settings(), storage)
    original = AssetScanHandler._scan_variant

    async def flaky(self, ctx, bucket, root, spec, variant, manifest, index, total, magic=None):
        if variant.variant == "beta":
            raise RuntimeError("boom-storage")
        return await original(self, ctx, bucket, root, spec, variant, manifest, index, total,
                              magic)

    monkeypatch.setattr(AssetScanHandler, "_scan_variant", flaky)
    spec = {"baseModelId": 1, "revision": "main", "storagePrefix": "s3://maas-models/" + prefix}
    asyncio.run(handler._run_pipeline(FakeCtx("401", spec), _spec(spec)))
    agg = _scan_report(storage, prefix)
    by_variant = {v["variant"]: v for v in agg["variants"]}
    assert by_variant["alpha"]["status"] == "ready"
    assert by_variant["beta"]["status"] == "failed"
    assert by_variant["beta"]["error"]["message"] == "boom-storage"
    assert agg["summary"]["total"] == 2 and agg["summary"]["failed"] == 1
    assert connector.results[0][1] == "succeeded"


def test_onnx_probe_timeout_is_inconclusive(monkeypatch, tmp_path):
    """子进程超时 → 受限不可判定（不阻断）。"""
    def _run(*_a, **_k):
        raise vf.subprocess.TimeoutExpired(cmd="onnx_probe", timeout=1)
    monkeypatch.setattr(vf.subprocess, "run", _run)
    ok, _err, phase, inconclusive = vf._probe_onnx(tmp_path / "m.onnx", _settings())
    assert not ok and inconclusive and phase == "check"


def test_onnx_probe_killed_is_inconclusive(monkeypatch, tmp_path):
    """子进程被信号杀死（OOM/CPU 限额）→ 受限不可判定。"""
    class _P:
        returncode = -9
        stdout = '{"ok": false, "phase": "check", "error": "Killed"}'
        stderr = ""
    monkeypatch.setattr(vf.subprocess, "run", lambda *_a, **_k: _P())
    ok, _err, _phase, inconclusive = vf._probe_onnx(tmp_path / "m.onnx", _settings())
    assert not ok and inconclusive


def test_onnx_probe_inconclusive_yields_warn(monkeypatch):
    """深度校验不可判定 → warn 且不阻断。"""
    _fake_onnx(monkeypatch)
    monkeypatch.setattr(vf, "_probe_onnx", lambda _p, _s: (False, "timeout", "check", True))
    check = _onnx_check(monkeypatch)
    assert check.ok and check.severity == "warn"
    assert check.reason_code == "onnx_check_inconclusive"


def test_zip_oversized_detection():
    """非 zip/小 zip 不误判；超限条目判定由 _ZIP_* 常量驱动。"""
    import io
    import zipfile

    from model_scanner import malware

    assert malware._zip_oversized(b"not-a-zip") is False
    buf = io.BytesIO()
    with zipfile.ZipFile(buf, "w") as zf:
        zf.writestr("a.txt", b"hi")
    assert malware._zip_oversized(buf.getvalue()) is False


def test_malware_depth_limited_when_probe_unavailable(monkeypatch, tmp_path):
    """受限子进程不可用（超时/超限）→ depthLimited 且提示跳过 picklescan/modelscan。"""
    from model_scanner import malware

    monkeypatch.setattr(malware, "_run_malware_probe", lambda _p, _s: None)
    monkeypatch.setattr(malware, "_clamav_scan", lambda _p, _s: (None, False))

    prefix = "p/"
    storage = FakeStorage({prefix + "w.bin": b"payload"})
    vf_obj = VariantFiles(variant="default", prefix=prefix, root_prefix=prefix,
                          files=["w.bin"], weights=["w.bin"])
    result = malware.scan_variant(storage, "b", vf_obj, _settings(staging_dir=str(tmp_path)))
    assert result.get("depthLimited") is True
    msgs = [f["message"] for sc in result["scanners"] for f in sc["findings"]]
    assert any("跳过 picklescan/modelscan" in m for m in msgs)


def test_format_of_magic_and_resolve():
    """魔数优先于后缀：.bin 实为 safetensors / 无后缀 GGUF 可识别。"""
    from model_scanner import variants as vf
    assert vf.format_of_magic(b"GGUF\x03\x00") == "gguf"
    assert vf.format_of_magic(b"SAFE" + b"\x00" * 4) == "safetensors"
    assert vf.format_of_magic(b"PK\x03\x04rest") == "bin"
    assert vf.format_of_magic(b"\x1f\x8b\x08") == "gzip"
    assert vf.format_of_magic(b"\x28\xb5\x2f\xfd") == "zstd"
    assert vf.format_of_magic(b"\x80\x04rest") == "pickle"
    assert vf.format_of_magic(b"\x00\x01\x02\x03") is None
    assert vf.resolve_format("model.bin", b"SAFE" + b"\x00" * 4) == "safetensors"
    assert vf.resolve_format("model.bin", b"\x00\x01") == "bin"
    assert vf.needs_magic("model.bin") and vf.needs_magic("weights")
    assert not vf.needs_magic("model.safetensors")


def test_suffixless_safetensors_grouped_via_magic():
    """无后缀但魔数为 safetensors 的文件经 magic_of 视为权重并入变体。"""
    from model_scanner import variants as vf
    keys = ["base-models/t/1/main/weights"]
    magic = {"weights": "safetensors"}
    variants = vf.identify_variants("s3://maas-models/base-models/t/1/main/", keys,
                                    magic_of=lambda r: magic.get(r))
    assert len(variants) == 1 and variants[0].variant == "default"
    assert variants[0].weights == ["weights"]


def test_report_file_format_uses_magic_override():
    """报告 files[].format 采用魔数覆盖（.bin 实为 safetensors）。"""
    import model_scanner.report as report
    v = vf.VariantFiles(variant="default", prefix="p/", root_prefix="p/",
                        files=["model.bin"], weights=["model.bin"])
    r = report.build_variant_report(
        tenant_id=0, model_id=1, revision="main", vf=v,
        storage_prefix="s3://b/p/", status="ready", disposition="allow",
        checks=[], statuses={"model.bin": "pass"}, hashes={"model.bin": None},
        sizes={"model.bin": 8}, architecture={}, quantization={},
        license_info={"declared": None, "matchType": "none", "status": "pass",
                      "evidence": None, "source": None},
        compatibility={"engines": [], "minVramMb": None, "cudaVersion": None,
                       "cpuOk": True, "macOk": False, "notes": None},
        attempts=1, duration_ms=5, formats={"model.bin": "safetensors"})
    assert r["files"][0]["format"] == "safetensors"


def _gguf_kv(entries):
    """构造 GGUF 头部 KV 段（支持 str/u32）。"""
    out = b""
    for key, vtype, val in entries:
        kb = key.encode()
        out += struct.pack("<Q", len(kb)) + kb + struct.pack("<I", vtype)
        if vtype == 8:
            vb = val.encode()
            out += struct.pack("<Q", len(vb)) + vb
        else:
            out += struct.pack("<I", val)
    return out


def _gguf_with(entries) -> bytes:
    body = _gguf_kv(entries)
    return b"GGUF" + struct.pack("<IQQ", 3, 0, len(entries)) + body


def test_extract_gguf_file_type_and_name():
    """GGUF general.file_type → ggufType + precision + algorithm。"""
    gguf = _gguf_with([("general.name", 8, "llama-small"), ("general.file_type", 4, 15)])
    storage = FakeStorage({"p/model.gguf": gguf,
                           "p/config.json": json.dumps({"model_type": "llama"}).encode()})
    v = VariantFiles(variant="default", prefix="p/", root_prefix="p/",
                     files=["model.gguf"], weights=["model.gguf"])
    _, quant, meta = md.extract_metadata(storage, "b", v, _settings())
    assert quant["ggufType"] == "Q4_K_M"
    assert quant["precision"] == "Q4_K_M"
    assert quant["algorithm"] == "llama.cpp"
    assert meta["ggufName"] == "llama-small"


def test_extract_safetensors_dtype_majority():
    """safetensors 头部 dtype 多数表决 → precision。"""
    hdr = {"a": {"dtype": "F16", "shape": [1], "data_offsets": [0, 2]},
           "b": {"dtype": "F16", "shape": [1], "data_offsets": [2, 4]},
           "c": {"dtype": "BF16", "shape": [1], "data_offsets": [4, 6]}}
    hjson = json.dumps(hdr).encode()
    raw = struct.pack("<Q", len(hjson)) + hjson + b"\x00" * 2
    storage = FakeStorage({"p/model.safetensors": raw})
    v = VariantFiles(variant="default", prefix="p/", root_prefix="p/",
                     files=["model.safetensors"], weights=["model.safetensors"])
    _, quant, meta = md.extract_metadata(storage, "b", v, _settings())
    assert quant["precision"] == "F16"
    assert meta["tensorDtype"] == "F16"


def test_extract_quantize_config_awq():
    """quantize_config.json（AWQ/GPTQ）补全量化字段。"""
    storage = FakeStorage({
        "p/config.json": b"{}",
        "p/quantize_config.json": json.dumps(
            {"quant_method": "awq", "bits": 4, "group_size": 128,
             "zero_point": True, "desc_act": False}).encode()})
    v = VariantFiles(variant="default", prefix="p/", root_prefix="p/", files=[], weights=[])
    _, quant, _ = md.extract_metadata(storage, "b", v, _settings())
    assert quant["algorithm"] == "awq"
    assert quant["bits"] == 4 and quant["groupSize"] == 128
    assert quant["sym"] is False and quant["descAct"] is False
    assert quant["precision"] == "int4"


def test_build_reasons_medium_yields_warn_reason():
    """security level=warn 时，medium findings → security_risk(medium) 原因。"""
    from model_scanner.report import build_reasons
    sec = {"level": "warn", "scanners": [{"tool": "picklescan", "findings": [
        {"severity": "medium", "message": "suspicious opcode", "path": "model.pt"}]}]}
    reasons = build_reasons(status="warn", disposition="warn", checks=[],
                            security=sec, license_info={})
    assert any(r["code"] == "security_risk" and r["severity"] == "medium" for r in reasons)
    assert not any(r["severity"] == "high" for r in reasons)


def test_report_schema_accepts_warn_security_level():
    """schema 校验：security.level=warn 的报告合法。"""
    from jsonschema import Draft202012Validator
    v = VariantFiles(variant="default", prefix="p/", root_prefix="p/",
                     files=["model.pt"], weights=["model.pt"])
    security = {"level": "warn", "sandbox": "unavailable",
                "scanners": [{"tool": "picklescan", "version": "0",
                              "findings": [{"severity": "medium", "message": "suspicious",
                                            "path": "model.pt"}]}]}
    report = build_variant_report(
        tenant_id=0, model_id=1, revision="main", vf=v, storage_prefix="s3://b/p/",
        status="warn", disposition="warn", checks=[], statuses={"model.pt": "ok"},
        hashes={"model.pt": None}, sizes={"model.pt": 4}, architecture={}, quantization={},
        license_info={"declared": None, "matchType": "none", "status": "pass",
                      "evidence": None, "source": None},
        compatibility={"engines": [], "minVramMb": None, "cudaVersion": None,
                       "cpuOk": True, "macOk": False, "notes": None},
        attempts=1, duration_ms=5, security=security)
    validator = Draft202012Validator(json.loads(SCHEMA_PATH.read_text(encoding="utf-8")))
    errors = sorted(validator.iter_errors(report), key=lambda e: e.path)
    assert not errors, "\n".join(f"{list(e.path)}: {e.message}" for e in errors)


def test_nested_gguf_dir_splits_per_file():
    """quantization/gguf/ 下多 gguf → 各自独立变体（深度 2）。"""
    from model_scanner import variants as vf
    prefix = "base-models/t/1/main/"
    keys = [prefix + "quantization/gguf/model-Q4_K_M.gguf",
            prefix + "quantization/gguf/model-Q8_0.gguf"]
    vs = vf.identify_variants("s3://maas-models/" + prefix, keys)
    assert {v.variant for v in vs} == {"q4_k_m", "q8_0"}
    for v in vs:
        assert v.prefix == prefix + "quantization/gguf/"


def test_nested_dir_single_variant_with_aux():
    """onnx/ 单权重+外部数据 → 一个变体，辅助文件并入。"""
    from model_scanner import variants as vf
    prefix = "base-models/t/1/main/"
    keys = [prefix + "onnx/model.onnx", prefix + "onnx/model.onnx_data"]
    vs = vf.identify_variants("s3://maas-models/" + prefix, keys)
    assert len(vs) == 1 and vs[0].variant == "onnx"
    assert set(vs[0].files) == {"model.onnx", "model.onnx_data"}
    assert vs[0].weights == ["model.onnx"]


def test_nested_depth_capped_at_two():
    """超过 2 层的目录并入第 2 层（避免无限递归）。"""
    from model_scanner import variants as vf
    prefix = "base-models/t/1/main/"
    keys = [prefix + "a/b/c/model.safetensors"]
    vs = vf.identify_variants("s3://maas-models/" + prefix, keys)
    assert len(vs) == 1 and vs[0].variant == "a-b"
    assert vs[0].prefix == prefix + "a/b/"
    assert vs[0].files == ["c/model.safetensors"]


def test_toplevel_subdir_variant_compat():
    """兼容：顶层子目录即变体。"""
    from model_scanner import variants as vf
    prefix = "base-models/t/1/main/"
    keys = [prefix + "sub/model.safetensors", prefix + "config.json"]
    vs = vf.identify_variants("s3://maas-models/" + prefix, keys)
    assert len(vs) == 1 and vs[0].variant == "sub"
    assert vs[0].shared == ["config.json"]


def test_normalized_variant_id_variants():
    """展示用归一化 ID：gguf/safetensors/awq 及兜底。"""
    from model_scanner.report import normalized_variant_id
    gguf = VariantFiles(variant="q4_k_m", prefix="p/", root_prefix="p/",
                        files=["m.gguf"], weights=["m.gguf"])
    assert normalized_variant_id(gguf, {}, {"ggufType": "Q4_K_M"}) == "gguf-q4_k_m"
    st = VariantFiles(variant="default", prefix="p/", root_prefix="p/",
                      files=["model.safetensors"], weights=["model.safetensors"])
    assert normalized_variant_id(st, {}, {"precision": "torch.float16"}) == "safetensors-float16"
    assert normalized_variant_id(st, {}, {"algorithm": "awq", "bits": 4}) == "awq-int4"
    fallback = VariantFiles(variant="my_var", prefix="p/", root_prefix="p/", files=[], weights=[])
    assert normalized_variant_id(fallback, {}, {}) == "my_var"


def test_parse_gguf_key_locate_robust():
    """键定位解析：即使前面有大段数据也能提取 general.file_type。"""
    from model_scanner import metadata as md
    body = b"\x00" * 200 + _gguf_kv([("general.file_type", 4, 15),
                                     ("general.name", 8, "m")])
    raw = b"GGUF" + struct.pack("<IQQ", 3, 0, 2) + body
    meta = md._parse_gguf(raw)
    assert meta.get("general.file_type") == 15
    assert meta.get("general.name") == "m"


def test_normalized_variant_id_gguf_filename_fallback():
    """GGUF 无 general.file_type 时用变体名（文件名量化）兜底。"""
    from model_scanner.report import normalized_variant_id
    v = VariantFiles(variant="q4_k_m", prefix="p/", root_prefix="p/",
                     files=["m.gguf"], weights=["m.gguf"])
    assert normalized_variant_id(v, {}, {}) == "gguf-q4_k_m"
    onnx = VariantFiles(variant="onnx", prefix="p/", root_prefix="p/",
                        files=["m.onnx"], weights=["m.onnx"])
    assert normalized_variant_id(onnx, {}, {}) == "onnx"


def test_root_multi_gguf_reports_do_not_collide():
    """根级多 GGUF：各自独立报告路径（不互相覆盖）+ 各自 normalizedId。"""
    prefix = "base-models/t/1/main/"
    storage = FakeStorage({
        prefix + "model-Q4_K_M.gguf": _gguf_with([("general.file_type", 4, 15)]),
        prefix + "model-Q8_0.gguf": _gguf_with([("general.file_type", 4, 7)]),
        prefix + "config.json": json.dumps({"model_type": "llama"}).encode(),
    })
    handler = AssetScanHandler(FakeConnector(), _settings(), storage)
    spec = {"baseModelId": 1, "revision": "main", "storagePrefix": "s3://maas-models/" + prefix}
    asyncio.run(handler._run_pipeline(FakeCtx("402", spec), _spec(spec)))
    report_files = [k for k in storage.puts if k.startswith(prefix + "_scan/")
                    and k.endswith("/report.json")]
    assert len(report_files) == 2, report_files
    agg = _scan_report(storage, prefix)
    nids = {v["variant"]: v.get("normalizedId") for v in agg["variants"]}
    assert nids.get("q4_k_m") == "gguf-q4_k_m"
    assert nids.get("q8_0") == "gguf-q8_0"
    assert not any(v["variant"] == "default" for v in agg["variants"])


def test_root_distinct_files_split_into_variants():
    """根级不同基名独立权重 → 各自变体（最小可部署单位）。"""
    from model_scanner import variants as vf
    prefix = "base-models/t/1/main/"
    keys = [prefix + "yolo26m-obb.pt", prefix + "yolo26m-pose.pt",
            prefix + "config.json"]
    vs = vf.identify_variants("s3://maas-models/" + prefix, keys)
    assert {v.variant for v in vs} == {"yolo26m-obb", "yolo26m-pose"}
    for v in vs:
        assert len(v.weights) == 1


def test_root_index_shards_merge():
    """存在 *.index.json → 索引引用分片合并为一个单位。"""
    from model_scanner import variants as vf
    prefix = "base-models/t/1/main/"
    keys = [prefix + "config.json", prefix + "model.safetensors.index.json",
            prefix + "model-00001-of-00002.safetensors",
            prefix + "model-00002-of-00002.safetensors"]
    idx = {"weight_map": {"a": "model-00001-of-00002.safetensors",
                          "b": "model-00002-of-00002.safetensors"}}
    vs = vf.identify_variants("s3://maas-models/" + prefix, keys,
                              read_json=lambda r: idx if r.endswith(".index.json") else None)
    assert len(vs) == 1 and vs[0].variant == "default"
    assert set(vs[0].weights) == {"model-00001-of-00002.safetensors",
                                  "model-00002-of-00002.safetensors"}


def test_root_samebase_shards_merge_without_index():
    """无索引但同基名分片 → 合并为一个单位。"""
    from model_scanner import variants as vf
    prefix = "base-models/t/1/main/"
    keys = [prefix + "pytorch_model-00001-of-00002.bin",
            prefix + "pytorch_model-00002-of-00002.bin"]
    vs = vf.identify_variants("s3://maas-models/" + prefix, keys)
    assert len(vs) == 1 and vs[0].variant == "default"
    assert len(vs[0].weights) == 2


def test_root_mixed_index_and_independent():
    """索引分片组 + 独立文件 → 两个单位（分片组用基名命名）。"""
    from model_scanner import variants as vf
    prefix = "base-models/t/1/main/"
    keys = [prefix + "model-00001-of-00002.safetensors",
            prefix + "model-00002-of-00002.safetensors",
            prefix + "classifier.pt"]
    idx = {"weight_map": {"a": "model-00001-of-00002.safetensors",
                          "b": "model-00002-of-00002.safetensors"}}
    vs = vf.identify_variants("s3://maas-models/" + prefix, keys,
                              read_json=lambda r: idx if r.endswith(".index.json") else None)
    assert {v.variant for v in vs} == {"model", "classifier"}


def test_component_role_heuristic():
    """组件词典命中目录 → role=component（roleSource=heuristic）。"""
    from model_scanner import variants as vf
    prefix = "base-models/t/1/main/"
    keys = [prefix + "vae/config.json", prefix + "vae/diffusion_pytorch_model.safetensors",
            prefix + "transformer/config.json", prefix + "transformer/model.safetensors"]
    vs = vf.identify_variants("s3://maas-models/" + prefix, keys)
    by = {v.variant: v for v in vs}
    assert by["vae"].role == "component" and by["vae"].role_source == "heuristic"
    assert by["transformer"].role == "component"


def test_component_role_pipeline_from_model_index():
    """model_index.json 声明的组件 → role=component（roleSource=pipeline）。"""
    from model_scanner import variants as vf
    prefix = "base-models/t/1/main/"
    keys = [prefix + "model_index.json", prefix + "my_custom_block/model.safetensors"]
    idx = {"_class_name": "X", "my_custom_block": ["diffusers", "X"]}
    vs = vf.identify_variants("s3://maas-models/" + prefix, keys,
                              read_json=lambda r: idx if r == "model_index.json" else None)
    assert len(vs) == 1
    assert vs[0].variant == "my_custom_block"
    assert vs[0].role == "component" and vs[0].role_source == "pipeline"


def test_model_role_default_for_regular_dirs_and_root():
    """普通目录/根级单位 → role=model。"""
    from model_scanner import variants as vf
    prefix = "base-models/t/1/main/"
    keys = [prefix + "quantization/gguf/model-Q4_K_M.gguf", prefix + "yolo26m-obb.pt"]
    vs = vf.identify_variants("s3://maas-models/" + prefix, keys)
    assert all(v.role == "model" for v in vs)


def test_report_includes_role():
    """报告根包含 role/roleSource。"""
    from model_scanner.report import build_variant_report
    v = VariantFiles(variant="vae", prefix="p/vae/", root_prefix="p/",
                     files=["model.safetensors"], weights=["model.safetensors"],
                     role="component", role_source="heuristic")
    r = build_variant_report(
        tenant_id=0, model_id=1, revision="main", vf=v, storage_prefix="s3://b/p/vae/",
        status="ready", disposition="allow", checks=[], statuses={"model.safetensors": "ok"},
        hashes={"model.safetensors": None}, sizes={"model.safetensors": 4},
        architecture={}, quantization={},
        license_info={"declared": None, "matchType": "none", "status": "pass",
                      "evidence": None, "source": None},
        compatibility={"engines": [], "minVramMb": None, "cudaVersion": None,
                       "cpuOk": True, "macOk": False, "notes": None},
        attempts=1, duration_ms=5)
    assert r["role"] == "component" and r["roleSource"] == "heuristic"


def test_pipeline_combined_variant_rollup():
    """管线仓库：汇总组件生成组合变体 default（role=pipeline），置首；不重扫。"""
    prefix = "base-models/t/1/main/"
    storage = FakeStorage({
        prefix + "model_index.json": json.dumps(
            {"_class_name": "X", "vae": ["diffusers", "AutoencoderKL"],
             "transformer": ["diffusers", "Y"]}).encode(),
        prefix + "vae/config.json": b"{}",
        prefix + "vae/diffusion_pytorch_model.safetensors": b"w" * 16,
        prefix + "transformer/config.json": b"{}",
        prefix + "transformer/diffusion_pytorch_model.safetensors": b"w" * 16,
    })
    handler = AssetScanHandler(FakeConnector(), _settings(), storage)
    spec = {"baseModelId": 1, "revision": "main", "storagePrefix": "s3://maas-models/" + prefix}
    asyncio.run(handler._run_pipeline(FakeCtx("500", spec), _spec(spec)))
    agg = _scan_report(storage, prefix)
    by = {v["variant"]: v for v in agg["variants"]}
    assert agg["variants"][0]["variant"] == "default"   # 组合为主
    assert by["default"]["role"] == "model"
    assert by["default"]["roleSource"] == "pipeline"
    assert by["vae"]["role"] == "component"
    assert by["transformer"]["role"] == "component"
    # 组合文件包含组件文件
    default_files = {f["path"] for f in by["default"]["files"]}
    assert "vae/diffusion_pytorch_model.safetensors" in default_files
    assert any(k.startswith(prefix + "_scan/") and k.endswith("/report.json") for k in storage.puts)


def test_verify_shared_index_not_false_missing_for_component():
    """根级共享索引被组件变体复用时，分片（归属权重变体）不应误判缺失。"""
    objs = {
        "p/model.safetensors.index.json": json.dumps(
            {"weight_map": {"a": "model-00001-of-00002.safetensors"}}).encode(),
        "p/model-00001-of-00002.safetensors": b"SAFE",
        "p/scheduler.pt": b"x",
    }
    storage = FakeStorage(objs)
    vf_obj = VariantFiles(variant="scheduler", prefix="p/", root_prefix="p/",
                          files=["scheduler.pt"], weights=["scheduler.pt"],
                          shared=["model.safetensors.index.json"])
    checks, statuses = vf.verify_variant(storage, "b", vf_obj, _settings())
    idx = [c for c in checks if c.kind == "index" and "safetensors-index" in c.tool]
    assert idx and all(c.ok for c in idx)
    assert statuses.get("model-00001-of-00002.safetensors") != "missing"
