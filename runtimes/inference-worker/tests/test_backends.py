# AI-MaaS - AI Model as a Service Platform
# Copyright (c) 2026 清如许 <solomonxu@163.com>
# SPDX-License-Identifier: Apache-2.0

"""后端选择、显存预检与 dry-run 后端单测。"""

from __future__ import annotations

import sys
import types

import pytest

from inference_worker.backends import select_backend
from inference_worker.backends.base import BackendUnavailable, LoadRequest
from inference_worker.backends.dry_run_backend import DryRunBackend


def test_select_backend_by_device() -> None:
    assert select_backend("auto", "cuda:0", False).name == "vllm"
    assert select_backend("auto", "cpu", False).name == "transformers"
    assert select_backend("transformers", "cuda:0", False).name == "transformers"
    assert select_backend("vllm", "cpu", False).name == "vllm"
    assert select_backend("vllm", "cpu", True).name == "dry-run"
    assert select_backend("auto", "dry-run", False).name == "dry-run"
    with pytest.raises(BackendUnavailable):
        select_backend("ollama", "cpu", False)


def test_dry_run_generate_and_adapters() -> None:
    backend = DryRunBackend()
    backend.load(LoadRequest(base_local="/tmp/base", lora_local="/tmp/lora",
                             lora_name="demo-lora"))
    result = backend.generate([{"role": "user", "content": "你好世界"}],
                              model="base", max_tokens=16)
    assert "你好世界" in result.text
    assert result.prompt_tokens > 0 and result.completion_tokens > 0
    adapters = backend.loaded_adapters()
    assert adapters and adapters[0]["name"] == "demo-lora"
    assert backend.health()["dryRun"] is True


def _fake_torch(monkeypatch, free: int, total: int) -> None:
    fake = types.ModuleType("torch")
    fake.cuda = types.SimpleNamespace(  # type: ignore[attr-defined]
        is_available=lambda: True,
        mem_get_info=lambda device: (free, total))
    monkeypatch.setitem(sys.modules, "torch", fake)


def test_gpu_preflight_rejects_when_free_memory_below_vllm_default(monkeypatch) -> None:
    from inference_worker.backends.vllm_backend import (
        GpuMemoryInsufficient,
        _preflight_gpu_memory,
    )

    _fake_torch(monkeypatch, free=28 * 1024 ** 3, total=64 * 1024 ** 3)
    with pytest.raises(GpuMemoryInsufficient, match="请先释放"):
        _preflight_gpu_memory("cuda:0", None)


def test_gpu_preflight_allows_explicit_low_utilization(monkeypatch) -> None:
    from inference_worker.backends.vllm_backend import _preflight_gpu_memory

    _fake_torch(monkeypatch, free=20 * 1024 ** 3, total=64 * 1024 ** 3)
    _preflight_gpu_memory("cuda:0", 0.2)


def test_gpu_preflight_allows_enough_free_memory(monkeypatch) -> None:
    from inference_worker.backends.vllm_backend import _preflight_gpu_memory

    _fake_torch(monkeypatch, free=63 * 1024 ** 3, total=64 * 1024 ** 3)
    _preflight_gpu_memory("cuda:0", None)


def test_vllm_backend_uses_request_gpu_memory_util(monkeypatch) -> None:
    """vLLM 显存利用率仅显式配置时传入；缺省交由 vLLM 自动预算。"""
    import sys
    import types

    captured: dict[str, object] = {}

    class FakeLLM:
        def __init__(self, **kwargs: object) -> None:
            captured.update(kwargs)

        def get_tokenizer(self) -> object:
            return object()

    fake = types.ModuleType("vllm")
    fake.LLM = FakeLLM  # type: ignore[attr-defined]
    monkeypatch.setitem(sys.modules, "vllm", fake)

    from inference_worker.backends.vllm_backend import VllmBackend

    backend = VllmBackend()
    backend.load(LoadRequest(base_local="/tmp/base", precision="bf16", gpu_memory_util=0.2))
    assert captured["gpu_memory_utilization"] == 0.2

    captured.clear()
    backend.load(LoadRequest(base_local="/tmp/base"))
    assert "gpu_memory_utilization" not in captured

    captured.clear()
    backend.load(LoadRequest(base_local="/tmp/base", max_model_len=4096))
    assert captured["max_model_len"] == 4096
