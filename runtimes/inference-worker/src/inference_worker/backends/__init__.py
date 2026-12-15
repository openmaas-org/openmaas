# AI-MaaS - AI Model as a Service Platform
# Copyright (c) 2026 清如许 <solomonxu@163.com>
# SPDX-License-Identifier: Apache-2.0

"""推理后端工厂与选择逻辑。"""

from __future__ import annotations

import logging

from inference_worker.backends.base import BackendUnavailable, InferenceBackend
from inference_worker.backends.dry_run_backend import DryRunBackend
from inference_worker.backends.llamacpp_backend import LlamaCppBackend
from inference_worker.backends.transformers_backend import TransformersBackend
from inference_worker.backends.vllm_backend import VllmBackend

logger = logging.getLogger(__name__)

SUPPORTED = ("vllm", "llama-cpp", "transformers", "dry-run")


def select_backend(name: str | None, device: str, dry_run: bool) -> InferenceBackend:
    """按 backend 名与设备选择后端。

    :param name: spec.backend / spec.engine / settings.backend（auto 表示按设备选择）
    :param device: 已解析设备（dry-run/cpu/cuda:0）
    :param dry_run: 是否强制 dry-run
    :raises BackendUnavailable: 后端不支持
    """
    if dry_run or device == "dry-run":
        return DryRunBackend()
    normalized = (name or "auto").strip().lower()
    if normalized in ("auto", ""):
        normalized = "vllm" if device.startswith("cuda") else "transformers"
    if normalized == "vllm":
        return VllmBackend()
    if normalized in ("llama-cpp", "llamacpp", "llama_cpp"):
        return LlamaCppBackend()
    if normalized == "transformers":
        return TransformersBackend()
    if normalized == "dry-run":
        return DryRunBackend()
    raise BackendUnavailable(f"unsupported inference backend: {name}")
