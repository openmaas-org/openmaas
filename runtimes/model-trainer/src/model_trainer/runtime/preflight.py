"""作业前置自检（preflight）：真正训练前校验运行环境与配置，失败即 fail-fast。

原则：
- 复用既有 :func:`model_trainer.training.runner.training_deps_available` 的依赖判定；
- 仅“**显式不兼容**”失败（如请求 `gpu` 但无 CUDA）；`auto` 不误伤（回退 CPU）；
- 产出 effective 环境信息供 log 事件，便于排障（M0 的“建议值”仅记录不覆盖）。
- 不依赖能力声明（镜像声明比对属 M1）。
"""

from __future__ import annotations

import platform
import sys
from dataclasses import dataclass, field
from typing import Any, Callable

from maas_runtime.protocol import ErrorCode


@dataclass
class PreflightResult:
    """自检结果：ok=False 时携带错误码与可读信息。"""

    ok: bool
    code: ErrorCode | None = None
    message: str = ""
    env: dict[str, Any] = field(default_factory=dict)


def _deps_available() -> bool:
    """默认依赖判定（延迟导入，避免污染 import 图）。"""
    try:
        from model_trainer.training.runner import training_deps_available
    except Exception:  # noqa: BLE001
        return False
    return training_deps_available()


def _cuda_available() -> bool:
    """CUDA 可用性（缺 torch 视为不可用）。"""
    try:
        import torch
    except Exception:  # noqa: BLE001
        return False
    return bool(torch.cuda.is_available())


def _torch_version() -> str | None:
    try:
        import torch

        return getattr(torch, "__version__", None)
    except Exception:  # noqa: BLE001
        return None


def run_preflight(
    *,
    backend: str = "",
    precision: str = "",
    deps_available: Callable[[], bool] = _deps_available,
    cuda_available: Callable[[], bool] = _cuda_available,
) -> PreflightResult:
    """执行前置自检。

    @param backend        请求后端（auto/gpu/cpu/dry-run，空视为 auto）
    @param precision      请求精度（可空）
    @param deps_available 依赖判定（可注入，便于单测）
    @param cuda_available CUDA 判定（可注入，便于单测）
    @return 自检结果（含 effective 环境）
    """
    cuda = bool(cuda_available())
    env: dict[str, Any] = {
        "python": ".".join(str(v) for v in sys.version_info[:3]),
        "machine": platform.machine(),
        "torch": _torch_version(),
        "cuda": cuda,
        "backend": backend or "auto",
        "precision": precision or "auto",
    }
    if not deps_available():
        return PreflightResult(
            False, ErrorCode.TRAINING_ENV_UNSUPPORTED,
            "训练依赖缺失（torch/transformers/peft/datasets）", env)
    if (backend or "").strip().lower() == "gpu" and not cuda:
        return PreflightResult(
            False, ErrorCode.TRAINING_ENV_UNSUPPORTED,
            "请求 GPU 训练但当前环境无可用 CUDA 设备", env)
    return PreflightResult(True, None, "", env)


def describe_preflight(result: PreflightResult) -> str:
    """effective 环境的人类可读描述（供 log 事件）。"""
    e = result.env
    return (f"preflight ok python={e.get('python')} machine={e.get('machine')} "
            f"torch={e.get('torch')} cuda={e.get('cuda')} "
            f"backend={e.get('backend')} precision={e.get('precision')}")


def classify_error(ex: BaseException) -> ErrorCode:
    """把训练异常粗分类为单源错误码（OOM→GPU_OOM；其余→TRAINING_FAILED）。"""
    msg = str(ex).lower()
    if "out of memory" in msg or "cuda oom" in msg:
        return ErrorCode.GPU_OOM
    return ErrorCode.TRAINING_FAILED
