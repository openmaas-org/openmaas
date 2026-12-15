# AI-MaaS - AI Model as a Service Platform
# Copyright (c) 2026 清如许 <solomonxu@163.com>
# SPDX-License-Identifier: Apache-2.0

"""llama.cpp 后端：GGUF 选择与工厂路由。"""

from __future__ import annotations

from inference_worker.backends import select_backend
from inference_worker.backends.llamacpp_backend import LlamaCppBackend, _select_gguf


def test_selects_q4_k_m_from_directory(tmp_path) -> None:
    (tmp_path / "model-Q5_K_M.gguf").write_text("x", encoding="utf-8")
    (tmp_path / "model-Q4_K_M.gguf").write_text("x", encoding="utf-8")
    (tmp_path / "mmproj-F16.gguf").write_text("x", encoding="utf-8")

    assert _select_gguf(str(tmp_path)).endswith("model-Q4_K_M.gguf")


def test_selects_single_gguf_file(tmp_path) -> None:
    model = tmp_path / "model.gguf"
    model.write_text("x", encoding="utf-8")

    assert _select_gguf(str(model)) == str(model)


def test_factory_routes_llama_cpp() -> None:
    backend = select_backend("llama-cpp", "cuda:0", False)

    assert isinstance(backend, LlamaCppBackend)
    assert backend.name == "llama-cpp"
