# AI-MaaS - AI Model as a Service Platform
# Copyright (c) 2026 清如许 <solomonxu@163.com>
# SPDX-License-Identifier: Apache-2.0

"""设备探测与训练后端选择（ROCm / CUDA / CPU / dry-run）。

设计要点：
- 不预先导入 torch（dry-run / CI 无 torch 也能运行）；需要时惰性导入。
- backend 取值 ``auto | gpu | cpu | dry-run``；缺省/未知一律回退 ``dry-run``（向后兼容）。
- ROCm 下 PyTorch 使用 ``cuda:0`` 语义，靠 ``torch.version.hip`` 判定。
"""

from __future__ import annotations

import logging
from typing import Any

logger = logging.getLogger(__name__)

BACKENDS: tuple[str, ...] = ("auto", "gpu", "rocm", "cuda", "cpu", "dry-run")
DEFAULT_BACKEND = "dry-run"

DEVICE_DRY_RUN = "dry-run"
DEVICE_GPU = "cuda:0"
DEVICE_CPU = "cpu"


def normalize_backend(value: str | None) -> str:
    """规整 backend：缺省/未知/空 → dry-run。"""
    if value is None:
        return DEFAULT_BACKEND
    normalized = str(value).strip().lower()
    return normalized if normalized in BACKENDS else DEFAULT_BACKEND


def _import_torch() -> Any | None:
    """惰性导入 torch；不可用返回 None。"""
    try:
        import torch  # noqa: PLC0415 - 惰性导入，避免 dry-run/CI 依赖 torch

        return torch
    except Exception:  # noqa: BLE001 - 未安装/加载失败均视为不可用
        return None


def _is_rocm(torch: Any) -> bool:
    """torch 是否为 ROCm 构建。"""
    version = getattr(torch, "version", None)
    return getattr(version, "hip", None) is not None


def resolve_device(prefer: str | None) -> str:
    """按偏好解析出实际设备：``dry-run`` / ``cuda:0`` / ``cpu``。"""
    backend = normalize_backend(prefer)
    if backend == DEVICE_DRY_RUN:
        return DEVICE_DRY_RUN
    if backend == DEVICE_CPU:
        return DEVICE_CPU

    torch = _import_torch()
    if torch is None:
        logger.warning("[DEVICE] torch 不可用，回退 cpu（backend=%s）", backend)
        return DEVICE_CPU

    cuda_available = bool(getattr(torch.cuda, "is_available", lambda: False)())
    if cuda_available:
        return DEVICE_GPU
    if backend in ("gpu", "rocm", "cuda"):
        logger.warning("[DEVICE] backend=%s 但未检测到可用 GPU，回退 cpu", backend)
    return DEVICE_CPU


def resolve_mode(device: str) -> str:
    """设备 → 运行模式标签（写入 artifact/job 的 mode）。"""
    if device == DEVICE_DRY_RUN:
        return "dry-run"
    if device == DEVICE_CPU:
        return "cpu"
    torch = _import_torch()
    if torch is not None and _is_rocm(torch):
        return "rocm-gpu"
    return "cuda-gpu"


def device_info(device: str) -> dict[str, Any]:
    """设备详情（用于日志/上报）。"""
    info: dict[str, Any] = {"device": device, "mode": resolve_mode(device)}
    torch = _import_torch()
    if torch is not None:
        info["torch"] = getattr(torch, "__version__", None)
        info["hip"] = getattr(getattr(torch, "version", None), "hip", None)
        info["cudaAvailable"] = bool(getattr(torch.cuda, "is_available", lambda: False)())
    return info
