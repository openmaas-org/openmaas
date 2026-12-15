# AI-MaaS - AI Model as a Service Platform
# Copyright (c) 2026 清如许 <solomonxu@163.com>
# SPDX-License-Identifier: Apache-2.0

"""imagegen 引擎/协议单测。"""

from __future__ import annotations

import pytest
from pydantic import ValidationError

from maas_runtime.protocol import WsPayloads
from imagegen_worker.engine import (
    DiffusersEngine,
    DryRunEngine,
    GenerationRequest,
    component_variant,
    create_engine,
    pipeline_class,
    single_safetensors,
)
from imagegen_worker.settings import ImageGenSettings


def test_dry_run_engine_lifecycle(tmp_path) -> None:
    engine = DryRunEngine()
    engine.load(tmp_path)
    engine.load_lora(tmp_path / "lora")
    result = engine.generate(GenerationRequest(
        prompt="cat", negative_prompt=None, width=512, height=512, steps=1,
        cfg=7.0, seed=42, scheduler="euler"))
    assert engine.ready
    assert result.data.startswith(b"\x89PNG")
    assert result.seed == 42
    engine.unload()
    assert not engine.ready


def test_auto_backend_falls_back_to_dry_run(monkeypatch) -> None:
    import builtins

    real_import = builtins.__import__

    def _raise_for_diffusers(name, *args, **kwargs):
        if name == "diffusers":
            raise ImportError("missing")
        return real_import(name, *args, **kwargs)

    monkeypatch.setattr(builtins, "__import__", _raise_for_diffusers)
    settings = ImageGenSettings(imagegen_backend="auto")
    assert isinstance(create_engine(settings), DryRunEngine)


def test_adapter_pair_is_required() -> None:
    with pytest.raises(ValidationError):
        WsPayloads.ImageGenTaskSpec(
            modelId="m", baseModelUri="s3://b/base", baseDigest="sha256:b",
            adapterUri="s3://b/lora", prompt="p")


def test_single_safetensors_detection(tmp_path) -> None:
    assert single_safetensors(tmp_path) is None
    single = tmp_path / "model.safetensors"
    single.write_bytes(b"x")
    assert single_safetensors(tmp_path) == single
    (tmp_path / "model_index.json").write_text("{}")
    assert single_safetensors(tmp_path) is None


def test_single_entry_marker_wins_with_model_index(tmp_path) -> None:
    (tmp_path / "model_index.json").write_text('{"_class_name":"QwenImage21Pipeline"}')
    weight = tmp_path / "sd_xl_base_1.0.safetensors"
    weight.write_bytes(b"x")
    (tmp_path / ".entry").write_text(weight.name)
    assert single_safetensors(tmp_path) == weight
    assert pipeline_class(tmp_path) == "QwenImage21Pipeline"


def test_component_variant_prefers_fp16(tmp_path) -> None:
    assert component_variant(tmp_path) is None
    (tmp_path / "unet").mkdir()
    (tmp_path / "unet" / "model.fp16.safetensors").write_bytes(b"x")
    assert component_variant(tmp_path) == "fp16"


def test_staged_qwen_advertises_condition_capability() -> None:
    engine = DiffusersEngine(staged_qwen=True)
    assert engine.supports_condition is True
