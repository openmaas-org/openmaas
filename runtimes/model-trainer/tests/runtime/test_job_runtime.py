# AI-MaaS - AI Model as a Service Platform
# Copyright (c) 2026 清如许 <solomonxu@163.com>
# SPDX-License-Identifier: Apache-2.0

"""job_runtime：rank/world 解析、config_templates 落盘与静默发射器。"""

from __future__ import annotations

import json

from model_trainer.runtime.job_runtime import (
    NullEmitter,
    dist_backend,
    is_rank_zero,
    local_rank,
    materialize_config_files,
    rank_and_world,
)


def test_rank_world_defaults(monkeypatch):
    for key in ("RANK", "WORLD_SIZE", "LOCAL_RANK", "MAAS_DIST_BACKEND"):
        monkeypatch.delenv(key, raising=False)
    assert rank_and_world() == (0, 1)
    assert is_rank_zero() is True
    assert local_rank() == 0
    assert dist_backend(1) == ""


def test_rank_world_override(monkeypatch):
    monkeypatch.setenv("RANK", "1")
    monkeypatch.setenv("WORLD_SIZE", "4")
    monkeypatch.setenv("LOCAL_RANK", "1")
    monkeypatch.setenv("MAAS_DIST_BACKEND", "nccl")
    assert rank_and_world() == (1, 4)
    assert is_rank_zero() is False
    assert local_rank() == 1
    assert dist_backend(4) == "nccl"


def test_materialize_config_files(tmp_path):
    files = {"ds_config.json": '{"zero":3}', "sub/plan.yaml": "stage: lora"}
    paths = materialize_config_files(str(tmp_path), json.dumps(files))
    assert len(paths) == 2
    assert (tmp_path / "ds_config.json").read_text(encoding="utf-8") == '{"zero":3}'
    assert (tmp_path / "sub" / "plan.yaml").read_text(encoding="utf-8") == "stage: lora"


def test_materialize_invalid_json_ignored(tmp_path):
    assert materialize_config_files(str(tmp_path), "{not-json") == []


def test_null_emitter_is_noop():
    emitter = NullEmitter()
    emitter.progress("train", 10)
    emitter.log("INFO", "x")
    emitter.result("succeeded")
    emitter.error("boom")
