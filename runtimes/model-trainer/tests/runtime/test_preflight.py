# AI-MaaS - AI Model as a Service Platform
# Copyright (c) 2026 清如许 <solomonxu@163.com>
# SPDX-License-Identifier: Apache-2.0

"""preflight 自检与错误分类单测（不依赖真实 torch，用注入替身）。"""

from __future__ import annotations

from maas_runtime.protocol import ErrorCode

from model_trainer.runtime.preflight import classify_error, describe_preflight, run_preflight


def _deps(ok: bool):
    return lambda: ok


def _cuda(ok: bool):
    return lambda: ok


def test_preflight_ok_on_cpu():
    r = run_preflight(backend="cpu", deps_available=_deps(True), cuda_available=_cuda(False))
    assert r.ok and r.code is None
    assert "preflight ok" in describe_preflight(r)


def test_preflight_deps_missing_fails():
    r = run_preflight(backend="cpu", deps_available=_deps(False), cuda_available=_cuda(True))
    assert not r.ok and r.code == ErrorCode.TRAINING_ENV_UNSUPPORTED
    assert "依赖缺失" in r.message


def test_preflight_gpu_requested_without_cuda_fails():
    r = run_preflight(backend="gpu", deps_available=_deps(True), cuda_available=_cuda(False))
    assert not r.ok and r.code == ErrorCode.TRAINING_ENV_UNSUPPORTED


def test_preflight_auto_without_cuda_is_ok():
    # auto 不误伤无 GPU 环境（回退 CPU），与 Jetson 回退口径一致
    r = run_preflight(backend="auto", deps_available=_deps(True), cuda_available=_cuda(False))
    assert r.ok and r.code is None


def test_classify_error():
    assert classify_error(RuntimeError("CUDA out of memory")) == ErrorCode.GPU_OOM
    assert classify_error(RuntimeError("std::bad_alloc: out of memory")) == ErrorCode.GPU_OOM
    assert classify_error(RuntimeError("shape mismatch")) == ErrorCode.TRAINING_FAILED
