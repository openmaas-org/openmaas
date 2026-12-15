# AI-MaaS - AI Model as a Service Platform
# Copyright (c) 2026 清如许 <solomonxu@163.com>
# SPDX-License-Identifier: Apache-2.0

"""训练状态（optimizer/scheduler/scaler/RNG）检查点工具。

设计目标：
- 自定义训练循环默认保存完整训练状态，恢复时优先加载；
- 参数分组/形状/类型不兼容时降级为仅权重，并给出明确原因；
- HF Trainer 已落盘的 optimizer/scheduler/scaler 由 manifest 自动识别，不重复实现。

文件约定：自定义循环写 ``training_state.pt``；HF Trainer 保持其原生
``optimizer.pt|optimizer.bin``、``scheduler.pt``、``scaler.pt``、``rng_state.pth``。
"""

from __future__ import annotations

import dataclasses
import json
from pathlib import Path
from typing import Any

STATE_FILE = "training_state.pt"
STATE_META_FILE = "training_state.json"
STATE_FORMAT_VERSION = 1
_HF_OPTIMIZER_FILES = ("optimizer.pt", "optimizer.bin")
_HF_SCHEDULER_FILES = ("scheduler.pt",)
_HF_SCALER_FILES = ("scaler.pt",)
_HF_RNG_FILES = ("rng_state.pth",)


@dataclasses.dataclass
class LoadResult:
    """训练状态加载结果。"""

    loaded: bool = False
    weights_only: bool = True
    step: int | None = None
    epoch: float | None = None
    reason: str = ""
    metadata: dict[str, Any] = dataclasses.field(default_factory=dict)


def _torch() -> Any:
    import torch  # noqa: PLC0415

    return torch


def _rng_state(torch: Any, capture: bool) -> dict[str, Any] | None:
    if not capture:
        return None
    state: dict[str, Any] = {"torch": torch.get_rng_state()}
    if torch.cuda.is_available():
        state["cuda"] = torch.cuda.get_rng_state_all()
    try:
        import random  # noqa: PLC0415

        state["python"] = random.getstate()
    except Exception:  # noqa: BLE001
        pass
    try:
        import numpy as np  # noqa: PLC0415

        state["numpy"] = np.random.get_state()
    except Exception:  # noqa: BLE001
        pass
    return state


def save_training_state(ckpt_dir: str | Path, *, optimizer: Any, scheduler: Any = None,
                        scaler: Any = None, step: int, epoch: float = 0.0,
                        strategy: str = "", save_optimizer: bool = True,
                        save_scheduler: bool = True, capture_rng: bool = False,
                        extra: dict[str, Any] | None = None) -> dict[str, Any]:
    """保存统一训练状态，返回 manifest 摘要。"""
    torch = _torch()
    root = Path(ckpt_dir)
    root.mkdir(parents=True, exist_ok=True)
    use_opt = bool(save_optimizer and optimizer is not None)
    use_sched = bool(save_scheduler and scheduler is not None)
    payload: dict[str, Any] = {
        "stateFormatVersion": STATE_FORMAT_VERSION,
        "strategy": strategy,
        "step": int(step),
        "epoch": float(epoch or 0.0),
        "hasOptimizer": use_opt,
        "hasScheduler": use_sched,
        "hasScaler": scaler is not None,
        "optimizerClass": type(optimizer).__name__ if optimizer is not None else None,
        "schedulerClass": type(scheduler).__name__ if scheduler is not None else None,
        "optimizer": optimizer.state_dict() if use_opt else None,
        "scheduler": scheduler.state_dict() if use_sched else None,
        "scaler": scaler.state_dict() if scaler is not None else None,
        "rng": _rng_state(torch, capture_rng),
    }
    if extra:
        payload["extra"] = extra
    meta = {k: payload.get(k) for k in (
        "stateFormatVersion", "strategy", "step", "epoch", "hasOptimizer",
        "hasScheduler", "hasScaler", "optimizerClass", "schedulerClass")}
    (root / STATE_META_FILE).write_text(
        json.dumps(meta, ensure_ascii=False, indent=2), encoding="utf-8")
    torch.save(payload, root / STATE_FILE)
    return inspect_checkpoint_state(root)


def _load_payload(path: Path, device: str) -> dict[str, Any]:
    torch = _torch()
    try:
        return torch.load(path, map_location=device, weights_only=False)
    except TypeError:  # 旧版 torch 无 weights_only 参数
        return torch.load(path, map_location=device)


def load_training_state(ckpt_dir: str | Path, *, optimizer: Any, scheduler: Any = None,
                        scaler: Any = None, device: str = "cpu",
                        restore_rng: bool = False,
                        strict: bool = False) -> LoadResult:
    """加载统一训练状态；不兼容时默认降级仅权重并返回原因。"""
    root = Path(ckpt_dir)
    path = root / STATE_FILE
    if not path.exists():
        return LoadResult(weights_only=True, reason="missing training_state.pt")
    try:
        payload = _load_payload(path, device)
    except Exception as ex:  # noqa: BLE001
        return LoadResult(weights_only=True, reason=f"load failed: {ex}")
    if not isinstance(payload, dict):
        return LoadResult(weights_only=True, reason="invalid training_state payload")
    version = int(payload.get("stateFormatVersion", 0) or 0)
    if version > STATE_FORMAT_VERSION:
        return LoadResult(weights_only=True, reason=f"unsupported stateFormatVersion={version}")
    meta = {
        "stateFormatVersion": version,
        "strategy": payload.get("strategy"),
        "step": payload.get("step"),
        "epoch": payload.get("epoch"),
        "hasOptimizer": bool(payload.get("hasOptimizer")),
        "hasScheduler": bool(payload.get("hasScheduler")),
        "hasScaler": bool(payload.get("hasScaler")),
    }
    restored_any = False
    try:
        if optimizer is not None and payload.get("hasOptimizer"):
            if payload.get("optimizerClass") and type(optimizer).__name__ != payload["optimizerClass"]:
                raise ValueError(f"optimizer class mismatch: {payload['optimizerClass']}")
            optimizer.load_state_dict(payload["optimizer"])
            restored_any = True
        if scheduler is not None and payload.get("hasScheduler"):
            if payload.get("schedulerClass") and type(scheduler).__name__ != payload["schedulerClass"]:
                raise ValueError(f"scheduler class mismatch: {payload['schedulerClass']}")
            scheduler.load_state_dict(payload["scheduler"])
            restored_any = True
        if scaler is not None and payload.get("hasScaler"):
            scaler.load_state_dict(payload["scaler"])
            restored_any = True
        if restore_rng and payload.get("rng"):
            state = payload["rng"]
            torch = _torch()
            if state.get("torch") is not None:
                torch.set_rng_state(state["torch"])
            if state.get("cuda") is not None and torch.cuda.is_available():
                torch.cuda.set_rng_state_all(state["cuda"])
            if state.get("python") is not None:
                import random  # noqa: PLC0415

                random.setstate(state["python"])
            if state.get("numpy") is not None:
                import numpy as np  # noqa: PLC0415

                np.random.set_state(state["numpy"])
    except Exception as ex:  # noqa: BLE001
        reason = f"state incompatible: {ex}"
        if strict:
            raise
        return LoadResult(weights_only=True, reason=reason, metadata=meta)
    if not restored_any:
        return LoadResult(weights_only=True, reason="weights-only checkpoint",
                          step=payload.get("step"), epoch=payload.get("epoch"),
                          metadata=meta)
    return LoadResult(loaded=True, weights_only=False,
                      step=payload.get("step"), epoch=payload.get("epoch"),
                      metadata=meta)


def inspect_checkpoint_state(ckpt_dir: str | Path) -> dict[str, Any]:
    """识别 checkpoint 训练状态，生成 manifest 摘要（HF Trainer 与自定义循环通用）。"""
    root = Path(ckpt_dir)
    files = {p.name: p.stat().st_size for p in root.rglob("*") if p.is_file()}
    has_custom = STATE_FILE in files
    meta: dict[str, Any] = {}
    if STATE_META_FILE in files:
        try:
            meta = json.loads((root / STATE_META_FILE).read_text(encoding="utf-8"))
        except Exception:  # noqa: BLE001
            meta = {}
    hf_opt = any(name in files for name in _HF_OPTIMIZER_FILES)
    has_opt = bool(meta.get("hasOptimizer")) if meta else (hf_opt or has_custom)
    has_sched = bool(meta.get("hasScheduler")) if meta else (
        any(name in files for name in _HF_SCHEDULER_FILES) or has_custom)
    has_scaler = bool(meta.get("hasScaler")) if meta else (
        any(name in files for name in _HF_SCALER_FILES) or has_custom)
    has_rng = any(name in files for name in _HF_RNG_FILES) or has_custom
    optimizer_bytes = sum(files.get(name, 0) for name in _HF_OPTIMIZER_FILES)
    if has_custom:
        optimizer_bytes += files.get(STATE_FILE, 0)
    kind = "hf-trainer" if hf_opt else ("custom-state" if has_custom else "weights-only")
    return {
        "stateFormatVersion": int(meta.get("stateFormatVersion", STATE_FORMAT_VERSION))
        if has_custom else 0,
        "checkpointKind": kind,
        "strategy": meta.get("strategy") or "",
        "hasOptimizer": has_opt,
        "hasScheduler": has_sched,
        "hasScaler": has_scaler,
        "hasRngState": has_rng,
        "optimizerBytes": optimizer_bytes,
        "resumeMode": "full" if has_opt else "weights",
    }
