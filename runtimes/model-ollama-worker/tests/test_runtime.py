# AI-MaaS - AI Model as a Service Platform
# Copyright (c) 2026 清如许 <solomonxu@163.com>
# SPDX-License-Identifier: Apache-2.0

"""build_modelfile 单测：基座 + LoRA 适配器（ADAPTER）Modelfile 构造。"""

from model_ollama_worker.runtime import OllamaRuntime, build_modelfile, select_gguf_file


def test_modelfile_base_only() -> None:
    assert build_modelfile("/data/base") == "FROM /data/base\n"


def test_modelfile_with_adapter() -> None:
    text = build_modelfile("/data/base", "/data/adapter")
    assert text == "FROM /data/base\nADAPTER /data/adapter\n"


def test_ollama_unload_sends_keep_alive_zero(monkeypatch) -> None:
    runtime = OllamaRuntime("http://ollama:11434", "qwen2.5:0.5b")
    calls = []
    monkeypatch.setattr(
        runtime, "_request_json",
        lambda path, payload, timeout: calls.append((path, payload, timeout)))
    runtime.unload()
    assert calls == [("/api/generate", {"model": "qwen2.5:0.5b", "keep_alive": 0}, 30)]


def test_select_gguf_prefers_q4_k_m(tmp_path) -> None:
    (tmp_path / "model-Q5_K_M.gguf").write_text("x", encoding="utf-8")
    (tmp_path / "model-Q4_K_M.gguf").write_text("x", encoding="utf-8")
    (tmp_path / "mmproj-F16.gguf").write_text("x", encoding="utf-8")
    assert select_gguf_file(str(tmp_path)) == str(tmp_path / "model-Q4_K_M.gguf")


def test_select_gguf_none_for_safetensors_dir(tmp_path) -> None:
    (tmp_path / "model.safetensors").write_text("x", encoding="utf-8")
    assert select_gguf_file(str(tmp_path)) is None
