# AI-MaaS - AI Model as a Service Platform
# Copyright (c) 2026 清如许 <solomonxu@163.com>
# SPDX-License-Identifier: Apache-2.0

"""作业事件 SDK：构造/校验/解析/映射，并对齐 job-event.schema.json。"""

from __future__ import annotations

import io
import json
from pathlib import Path

import jsonschema
import pytest

from maas_runtime import job_events


def _schema():
    root = Path(__file__).resolve().parents[3]
    schema = json.loads((root / "docs/protocol/runtime/job-event.schema.json").read_text(encoding="utf-8"))
    return jsonschema.Draft202012Validator(schema)


def test_emitter_outputs_valid_json_lines():
    buf = io.StringIO()
    em = job_events.JobEmitter(stream=buf, job_id="job-1")
    em.progress("train", 10, step=1, total_steps=100, metrics={"loss": 1.2}, eta_seconds=30)
    em.log("INFO", "start", seq=1)
    em.result("succeeded", output_uri="s3://b/o", size_bytes=100, duration_ms=1000)
    em.error("boom", code="5000")

    validator = _schema()
    lines = [line for line in buf.getvalue().splitlines() if line.strip()]
    assert len(lines) == 4
    for line in lines:
        validator.validate(json.loads(line))
    assert json.loads(lines[0])["jobId"] == "job-1"


def test_validate_rejects_invalid():
    with pytest.raises(ValueError):
        job_events.validate({"type": "progress", "progress": 10})  # 缺 phase
    with pytest.raises(ValueError):
        job_events.validate({"type": "log", "level": "TRACE", "message": "x"})
    with pytest.raises(ValueError):
        job_events.validate({"type": "result", "status": "ok"})
    with pytest.raises(ValueError):
        job_events.validate({"type": "progress", "phase": "t", "progress": 200})


def test_parse_event_variants():
    ok = job_events.parse_event('{"type":"progress","phase":"train","progress":5,"step":1,"totalSteps":10}')
    assert ok is not None and ok["phase"] == "train" and ok["totalSteps"] == 10
    assert job_events.parse_event("plain text line") is None
    assert job_events.parse_event("{not json}") is None
    assert job_events.parse_event('{"type":"unknown"}') is None
    assert job_events.parse_event('{"type":"progress","progress":5}') is None  # 缺 phase


def test_iter_events_skips_plain_lines():
    lines = ["hello", '{"type":"log","level":"INFO","message":"ok"}', "", "world"]
    events = list(job_events.iter_events(lines))
    assert len(events) == 1 and events[0]["message"] == "ok"


def test_to_task_mapping():
    name, payload = job_events.to_task(job_events.build_progress("train", 50, step=5, total_steps=10))
    assert name == "TASK_PROGRESS" and payload["phase"] == "train" and payload["progress"] == 50

    name, payload = job_events.to_task(job_events.build_log("WARN", "slow"))
    assert name == "TASK_LOG" and payload["level"] == "WARN"

    name, payload = job_events.to_task(job_events.build_result("succeeded", output_uri="s3://b/o"))
    assert name == "TASK_RESULT" and payload["status"] == "succeeded"

    name, payload = job_events.to_task(job_events.build_error("oom"))
    assert name == "TASK_ERROR" and payload["code"] == 5000 and payload["retryable"] is False


def test_error_code_single_source_retryable():
    from maas_runtime.protocol import ErrorCode

    # 构造侧：枚举/整数/数值串统一归一化为数值字符串
    assert job_events.build_error("e", code=ErrorCode.GPU_OOM)["code"] == "4200"
    assert job_events.build_error("e", code=4402)["code"] == "4402"
    assert job_events.build_error("e", code="4300")["code"] == "4300"
    assert "code" not in job_events.build_error("e")

    # 映射侧：retryable 由单源枚举判定
    _, p = job_events.to_task(job_events.build_error("oom", code=ErrorCode.GPU_OOM))
    assert p["code"] == 4200 and p["retryable"] is True
    _, p = job_events.to_task(job_events.build_error("env", code=ErrorCode.TRAINING_ENV_UNSUPPORTED))
    assert p["code"] == 4402 and p["retryable"] is False
    _, p = job_events.to_task(job_events.build_error("x", code="9999"))  # 未知码：不可重试兜底
    assert p["code"] == 9999 and p["retryable"] is False


def test_emitted_events_validate_via_schema_for_all_types():
    validator = _schema()
    for event in (
        job_events.build_progress("data", 0),
        job_events.build_log("DEBUG", "x"),
        job_events.build_result("cancelled"),
        job_events.build_error("e"),
    ):
        validator.validate(event)
