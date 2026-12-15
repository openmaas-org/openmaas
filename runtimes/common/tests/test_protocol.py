# AI-MaaS - AI Model as a Service Platform
# Copyright (c) 2026 清如许 <solomonxu@163.com>
# SPDX-License-Identifier: Apache-2.0

"""WS 协议双向校验的 Python 端：与 docs/protocol/ws-message-schema.json 对齐。"""

from __future__ import annotations

import json
from pathlib import Path

import pytest
from jsonschema import Draft202012Validator
from pydantic import ValidationError

from maas_runtime.protocol import MessageType, RuntimeType, validate_message

SCHEMA_PATH = Path(__file__).resolve().parents[3] / "docs" / "protocol" / "ws-message-schema.json"

VALID_SAMPLES = [
    {"type": "AUTH", "msgId": "m1", "runtimeType": "model-trainer", "nodeId": "n1",
     "tenantId": 1, "timestamp": 1730000000000, "payload": {"token": "boot-token"}},
    {"type": "AUTH_ACK", "msgId": "m2", "runtimeType": "model-trainer", "nodeId": "n1",
     "tenantId": 1, "timestamp": 1730000000001,
     "payload": {"ok": True, "serverTime": 1730000000001, "heartbeatIntervalSeconds": 30}},
    {"type": "NODE_REGISTER", "msgId": "m3", "runtimeType": "model-trainer", "nodeId": "n1",
     "tenantId": 1, "timestamp": 1730000000002,
     "payload": {"capabilities": {"gpuType": "A100-80G", "gpuCount": 2, "gpuMemMb": 81920},
                 "runningTasks": [],
                 "runtimeCapabilities": {"backends": ["vllm", "transformers"]}}},
    {"type": "NODE_STATUS", "msgId": "m4", "runtimeType": "model-inference-worker", "nodeId": "n2",
     "tenantId": 1, "timestamp": 1730000000003, "payload": {"status": "busy", "gpuUtil": 0.72}},
    {"type": "PING", "msgId": "m5", "runtimeType": "model-puller", "nodeId": "n3",
     "tenantId": 1, "timestamp": 1730000000004},
    {"type": "TASK_ASSIGN", "msgId": "m6", "taskId": "t1", "runtimeType": "model-trainer",
     "nodeId": "n1", "tenantId": 1, "timestamp": 1730000000005,
     "payload": {"component": "model-trainer", "timeoutSeconds": 86400,
                 "spec": {"baseModelUri": "s3://m/base", "datasetUri": "s3://m/data",
                          "method": "qlora", "outputUri": "s3://m/out"}}},
    {"type": "TASK_ASSIGN", "msgId": "m7", "taskId": "t2", "runtimeType": "model-puller",
     "nodeId": "n3", "tenantId": 1, "timestamp": 1730000000006,
     "payload": {"component": "model-puller", "timeoutSeconds": 3600,
                 "spec": {"source": "hf", "repoId": "Qwen/Qwen2.5-7B", "targetUri": "s3://m/base/qwen"}}},
    {"type": "TASK_ACK", "msgId": "m8", "taskId": "t1", "runtimeType": "model-trainer",
     "nodeId": "n1", "tenantId": 1, "timestamp": 1730000000007, "payload": {"accepted": True}},
    {"type": "TASK_PROGRESS", "msgId": "m9", "taskId": "t1", "runtimeType": "model-trainer",
     "nodeId": "n1", "tenantId": 1, "timestamp": 1730000000008,
     "payload": {"phase": "train", "progress": 42, "step": 100, "totalSteps": 238,
                 "metrics": {"loss": 0.81}}},
    {"type": "TASK_SNAPSHOT", "msgId": "m9b", "taskId": "img1",
     "runtimeType": "imagegen-worker", "nodeId": "n5", "tenantId": 1,
     "timestamp": 1730000000008,
     "payload": {"step": 6, "totalSteps": 30, "bucket": "maas-models",
                 "key": "images/1/img1/snapshots/step-0006.png",
                 "checksum": "sha256:snapshot", "sizeBytes": 1234}},
    {"type": "TASK_LOG", "msgId": "m10", "taskId": "t1", "runtimeType": "model-trainer",
     "nodeId": "n1", "tenantId": 1, "timestamp": 1730000000009,
     "payload": {"level": "INFO", "message": "epoch 1 done", "seq": 7}},
    {"type": "TASK_RESULT", "msgId": "m11", "taskId": "t1", "runtimeType": "model-trainer",
     "nodeId": "n1", "tenantId": 1, "timestamp": 1730000000010,
     "payload": {"status": "succeeded", "outputUri": "s3://m/out", "durationMs": 123456}},
    {"type": "TASK_ERROR", "msgId": "m12", "taskId": "t3", "runtimeType": "model-trainer",
     "nodeId": "n1", "tenantId": 1, "timestamp": 1730000000011,
     "payload": {"code": 4200, "message": "CUDA out of memory", "retryable": True}},
    {"type": "TASK_CANCEL", "msgId": "m13", "taskId": "t1", "runtimeType": "model-trainer",
     "nodeId": "n1", "tenantId": 1, "timestamp": 1730000000012, "payload": {"reason": "user"}},
    {"type": "CONFIG_UPDATE", "msgId": "m14", "runtimeType": "model-inference-worker", "nodeId": "n2",
     "tenantId": 1, "timestamp": 1730000000013, "payload": {"params": {"logLevel": "DEBUG"}}},
    {"type": "TASK_ASSIGN", "msgId": "m15", "taskId": "t4", "runtimeType": "model-inference-worker",
     "nodeId": "n2", "tenantId": 1, "timestamp": 1730000000014,
     "payload": {"component": "model-inference-worker", "timeoutSeconds": 600,
                 "spec": {"endpointId": "t4", "modelUri": "s3://m/base",
                          "baseModelUri": "s3://m/base", "engine": "transformers",
                          "backend": "transformers", "precision": "fp32", "device": "cpu",
                          "port": 8000, "adapterUri": "s3://m/lora", "loraUri": "s3://m/lora",
                          "loraName": "demo-lora", "maxLoras": 1, "maxLoraRank": 16,
                          "dryRun": False}}},
    {"type": "GPU_REGISTER", "msgId": "m16", "runtimeType": "gpu-agent", "nodeId": "n4",
     "tenantId": 0, "timestamp": 1730000000015,
     "payload": {"hostname": "solomon-395", "ipAddress": "192.0.2.100",
                 "rocmVersion": "7.2.53211",
                 "gpus": [{"deviceIndex": 0, "vendor": "amd", "arch": "gfx1151",
                           "vramTotalBytes": 68719476736}]}},
    {"type": "GPU_REPORT", "msgId": "m17", "runtimeType": "gpu-agent", "nodeId": "n4",
     "tenantId": 0, "timestamp": 1730000000016,
     "payload": {"hostname": "solomon-395", "ipAddress": "192.0.2.100",
                 "gpus": [{"deviceIndex": 0, "vramTotalBytes": 68719476736,
                           "vramUsedBytes": 8000000000, "vramFreeBytes": 60719476736,
                           "utilPercent": 12, "tempC": 48, "powerW": 35, "state": "active",
                           "containers": [{"name": "maas-inference-worker", "pids": [274],
                                           "vramUsedBytes": 8000000000, "taskId": "2104",
                                           "runtimeType": "inference-worker"}]}]}},
    {"type": "TASK_ASSIGN", "msgId": "m19", "taskId": "img1", "runtimeType": "imagegen-worker",
     "nodeId": "n5", "tenantId": 1, "timestamp": 1730000000018,
     "payload": {"component": "imagegen-worker", "timeoutSeconds": 300,
                 "spec": {"modelId": "sdxl-base-1.0",
                          "baseModelUri": "s3://maas-models/base/sdxl/",
                          "baseDigest": "sha256:sdxl-base",
                          "prompt": "a cat", "width": 1024, "height": 1024,
                          "steps": 30, "cfg": 7.0, "scheduler": "euler",
                          "outputBucket": "maas-models", "outputPrefix": "images/1/",
                          "postprocess": {"watermark": True, "nsfw": True}}}},
    {"type": "NODE_STATUS", "msgId": "m18", "runtimeType": "model-trainer", "nodeId": "n1",
     "tenantId": 0, "timestamp": 1730000000017,
     "payload": {"status": "busy",
                 "tasks": [{"taskId": "t1", "runtimeType": "model-trainer", "gpuIndex": 0,
                            "vramUsedBytes": 9000000000,
                            "lastActiveAt": "2026-09-29T00:00:00Z"}]}},
]

INVALID_SAMPLES = [
    # 缺 tenantId
    {"type": "PING", "msgId": "x1", "runtimeType": "model-puller", "nodeId": "n3", "timestamp": 1},
    # 未知错误码
    {"type": "TASK_ERROR", "msgId": "x3", "taskId": "t", "runtimeType": "model-trainer",
     "nodeId": "n1", "tenantId": 1, "timestamp": 1,
     "payload": {"code": 9999, "message": "x", "retryable": True}},
    # pull spec 缺 targetUri
    {"type": "TASK_ASSIGN", "msgId": "x4", "taskId": "t", "runtimeType": "model-puller",
     "nodeId": "n3", "tenantId": 1, "timestamp": 1,
     "payload": {"component": "model-puller", "timeoutSeconds": 10,
                 "spec": {"source": "hf", "repoId": "r"}}},
    # serve spec 非法 engine
    {"type": "TASK_ASSIGN", "msgId": "x6", "taskId": "t", "runtimeType": "model-inference-worker",
     "nodeId": "n2", "tenantId": 1, "timestamp": 1,
     "payload": {"component": "model-inference-worker", "timeoutSeconds": 10,
                 "spec": {"modelUri": "s3://m/base", "engine": "tpu", "port": 8000}}},
    # GPU_REPORT 缺 vramFreeBytes
    {"type": "GPU_REPORT", "msgId": "x7", "runtimeType": "gpu-agent", "nodeId": "n4",
     "tenantId": 0, "timestamp": 1,
     "payload": {"gpus": [{"deviceIndex": 0, "vramTotalBytes": 64, "vramUsedBytes": 8}]}},
]


# schema 拒绝但 pydantic 为前向兼容而容忍：未知 runtimeType / payload 多余字段
SCHEMA_ONLY_INVALID = [
    {"type": "PING", "msgId": "x2", "runtimeType": "model-unknown", "nodeId": "n3",
     "tenantId": 1, "timestamp": 1},
    {"type": "TASK_ACK", "msgId": "x5", "taskId": "t", "runtimeType": "model-trainer",
     "nodeId": "n1", "tenantId": 1, "timestamp": 1,
     "payload": {"accepted": True, "unexpected": 1}},
]


@pytest.fixture(scope="module")
def schema_validator() -> Draft202012Validator:
    schema = json.loads(SCHEMA_PATH.read_text(encoding="utf-8"))
    validator = Draft202012Validator(schema)
    validator.check_schema(schema)
    return validator


@pytest.mark.parametrize("sample", VALID_SAMPLES, ids=lambda s: s["type"])
def test_valid_samples_pass_json_schema(schema_validator, sample):
    errors = sorted(schema_validator.iter_errors(sample), key=lambda e: e.path)
    assert not errors, [e.message for e in errors]


@pytest.mark.parametrize("sample", VALID_SAMPLES, ids=lambda s: s["type"])
def test_valid_samples_parse_with_pydantic(sample):
    envelope = validate_message(sample)
    assert envelope.type is MessageType(sample["type"])
    assert envelope.runtimeType is RuntimeType(sample["runtimeType"])


@pytest.mark.parametrize("sample", INVALID_SAMPLES, ids=lambda s: s["msgId"])
def test_invalid_samples_fail_json_schema(schema_validator, sample):
    assert list(schema_validator.iter_errors(sample))


@pytest.mark.parametrize("sample", SCHEMA_ONLY_INVALID, ids=lambda s: s["msgId"])
def test_schema_only_invalid_fail_json_schema(schema_validator, sample):
    assert list(schema_validator.iter_errors(sample))


def test_unknown_runtime_type_is_tolerated():
    envelope = validate_message({"type": "PING", "msgId": "x2", "runtimeType": "model-unknown",
                                 "nodeId": "n3", "tenantId": 1, "timestamp": 1})
    assert envelope.runtimeType is RuntimeType.UNKNOWN


def test_extra_payload_field_is_ignored():
    envelope = validate_message({"type": "TASK_ACK", "msgId": "x5", "taskId": "t",
                                 "runtimeType": "model-trainer", "nodeId": "n1",
                                 "tenantId": 1, "timestamp": 1,
                                 "payload": {"accepted": True, "unexpected": 1}})
    assert envelope.payload["accepted"] is True


@pytest.mark.parametrize("sample", INVALID_SAMPLES, ids=lambda s: s["msgId"])
def test_invalid_samples_fail_pydantic(sample):
    with pytest.raises((ValidationError, ValueError)):
        validate_message(sample)


def test_legacy_model_server_falls_back_to_unknown():
    from maas_runtime.protocol import RuntimeType
    assert RuntimeType("model-server") == RuntimeType.UNKNOWN
