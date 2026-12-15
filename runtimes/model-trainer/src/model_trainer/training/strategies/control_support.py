# AI-MaaS - AI Model as a Service Platform
# Copyright (c) 2026 清如许 <solomonxu@163.com>
# SPDX-License-Identifier: Apache-2.0

"""训练控制共享适配层。

- HF/TRL Trainer：统一 callback（暂停/恢复、动态 lr、取消/保存指令）+ 检查点上传；
- 自定义循环：复用 :class:`TrainControl` 的 tick/save；
- 新增策略默认复用本模块，避免各策略重复实现控制语义。
"""

from __future__ import annotations

import json
import logging
from pathlib import Path
from typing import Any, Callable

from model_trainer.training.checkpoint import (
    prune_checkpoints,
    sha256_of_dir,
    upload_checkpoint,
)
from model_trainer.training.state import inspect_checkpoint_state
from model_trainer.training.control import TrainControl
from model_trainer.metrics.report import MetricsReporter, extract_hf_metrics
from model_trainer.training.state import LoadResult, load_training_state, save_training_state

logger = logging.getLogger(__name__)


def apply_hf_lr(trainer: Any, lr: float) -> bool:
    """把学习率应用到 HF Trainer 的 optimizer 与 scheduler.base_lrs。"""
    optimizer = getattr(trainer, "optimizer", None)
    if optimizer is None:
        return False
    for group in optimizer.param_groups:
        group["lr"] = lr
    scheduler = getattr(trainer, "lr_scheduler", None)
    base = getattr(scheduler, "base_lrs", None)
    if isinstance(base, list):
        scheduler.base_lrs = [lr for _ in base]
    return True


def apply_hf_step(ctl: TrainControl, control: Any, *, step: int, epoch: float,
                  trainer: Any = None) -> None:
    """HF Trainer 每步控制：冻结等待、动态 lr、取消/保存并退出。"""
    ctl.wait_if_paused()
    lr = ctl.lr_override()
    if lr is not None and trainer is not None and apply_hf_lr(trainer, lr):
        ctl.mark_lr(lr)
        ctl.log(f"动态学习率覆盖 lr={lr}")
    directives = ctl.tick(step=step, epoch=epoch)
    if directives.save:
        control.should_save = True
    if directives.stop:
        control.should_training_stop = True


def find_checkpoint_dir(output_dir: str | Path, step: int) -> Path | None:
    """定位本地 checkpoint 目录（优先精确 step，回退最新）。"""
    root = Path(output_dir)
    exact = root / f"checkpoint-{step}"
    if exact.exists():
        return exact
    dirs = sorted((p for p in root.glob("checkpoint-*") if p.is_dir()),
                  key=lambda p: int(p.name.split("-")[-1]) if p.name.split("-")[-1].isdigit() else 0)
    return dirs[-1] if dirs else None


def upload_trainer_checkpoint(ctx: Any, output_dir: str | Path, *, step: int,
                              epoch: float = 0.0,
                              log: Callable[[str], None] | None = None) -> bool:
    """上传 HF Trainer 落盘的 checkpoint；失败只告警，不阻断训练。"""
    if not getattr(ctx, "main_process", True):
        return False
    ckpt_dir = find_checkpoint_dir(output_dir, step)
    if ckpt_dir is None:
        return False
    try:
        upload_checkpoint(ctx.storage, ctx.bucket, ctx.base_prefix,
                          ckpt_dir, step, device=ctx.config.device, epoch=epoch)
        keep = int(getattr(getattr(ctx, "checkpoint", None), "keep", 0) or 0)
        removed = prune_checkpoints(ctx.storage, ctx.bucket, ctx.base_prefix, keep) if keep > 0 else 0
        files = [p for p in ckpt_dir.rglob("*") if p.is_file()]
        checksum = sha256_of_dir(ckpt_dir)
        manifest = {
            "step": step,
            "epoch": epoch,
            "device": ctx.config.device,
            "sha256": checksum,
            "files": sorted(p.relative_to(ckpt_dir).as_posix() for p in files),
            **inspect_checkpoint_state(ckpt_dir),
        }
        reporter = getattr(ctx, "checkpoint_report", None)
        if reporter is not None:
            try:
                reporter(step=step, epoch=epoch,
                         uri=f"s3://{ctx.bucket}/{ctx.base_prefix.rstrip('/')}/checkpoints/step_{step}/",
                         sizeBytes=sum(p.stat().st_size for p in files),
                         fileCount=len(files), checksum=checksum,
                         device=ctx.config.device,
                         manifest=json.dumps(manifest, ensure_ascii=False))
            except Exception as ex:  # noqa: BLE001
                logger.warning("[CTL] checkpoint report failed step=%s: %s", step, ex)
        msg = f"已保存检查点 step={step}" + (f"（清理旧检查点 {removed} 个文件）" if removed else "")
        (log or getattr(ctx, "log", lambda _m: None))(msg)
        return True
    except Exception as ex:  # noqa: BLE001 - 检查点上传失败不阻断训练
        logger.warning("[CTL] upload checkpoint failed step=%s: %s", step, ex)
        return False


def build_hf_control_callback(ctx: Any, holder: dict[str, Any] | None = None,
                              log: Callable[[str], None] | None = None,
                              report_metrics: Callable[[int, int, dict[str, Any]], None] | None = None) -> Any:
    """构造通用 HF Trainer 控制回调（暂停/恢复、动态 lr、取消/保存、指标上报）。"""
    from transformers import TrainerCallback  # noqa: PLC0415

    ctl = TrainControl.from_ctx(ctx, log=log or getattr(ctx, "log", None))
    box = holder if holder is not None else {}

    class _ControlCallback(TrainerCallback):
        def on_step_end(self, args: Any, state: Any, control: Any, **kw: Any) -> None:
            apply_hf_step(ctl, control,
                          step=int(getattr(state, "global_step", 0) or 0),
                          epoch=float(getattr(state, "epoch", 0) or 0),
                          trainer=box.get("trainer"))

        def on_log(self, args: Any, state: Any, control: Any, logs: dict | None = None,
                   **kw: Any) -> None:
            if report_metrics is None:
                return
            step = int(getattr(state, "global_step", 0) or 0)
            total = int(getattr(state, "max_steps", 0) or 0)
            report_metrics(step, total, extract_hf_metrics(logs))

        def on_save(self, args: Any, state: Any, control: Any, **kw: Any) -> None:
            upload_trainer_checkpoint(
                ctx, getattr(args, "output_dir", ""),
                step=int(getattr(state, "global_step", 0) or 0),
                epoch=float(getattr(state, "epoch", 0) or 0), log=log)

    return _ControlCallback()


def load_state_for_ctx(ctx: Any, *, optimizer: Any, scheduler: Any = None,
                       scaler: Any = None, restore_rng: bool = False) -> LoadResult:
    """自定义循环恢复训练状态；resume_mode=weights 时强制仅权重。"""
    resume = getattr(ctx, "resume_dir", None)
    ckpt = getattr(ctx, "checkpoint", None)
    if resume is None:
        return LoadResult(weights_only=True, reason="no resume_dir")
    if str(getattr(ckpt, "resume_mode", "auto")) == "weights":
        (getattr(ctx, "log", lambda _m: None))("[CKPT] resume_mode=weights，跳过优化器状态恢复")
        return LoadResult(weights_only=True, reason="resume_mode=weights")
    result = load_training_state(
        resume, optimizer=optimizer, scheduler=scheduler, scaler=scaler,
        device=str(getattr(getattr(ctx, "config", None), "device", "cpu")),
        restore_rng=restore_rng)
    log = getattr(ctx, "log", lambda _m: None)
    if result.loaded:
        log(f"[CKPT] 已恢复训练状态 step={result.step} epoch={result.epoch}")
    else:
        log(f"[CKPT] 训练状态未恢复，按仅权重继续: {result.reason}")
    return result


def save_state_for_ctx(ctx: Any, ckpt_dir: Any, *, optimizer: Any, scheduler: Any = None,
                       scaler: Any = None, step: int, epoch: float, strategy: str,
                       model_save: Callable[[Path], None] | None = None) -> dict[str, Any]:
    """自定义循环统一保存模型/优化器/调度器/scaler/RNG。"""
    root = Path(ckpt_dir)
    root.mkdir(parents=True, exist_ok=True)
    if model_save is not None:
        model_save(root)
    ckpt = getattr(ctx, "checkpoint", None)
    return save_training_state(
        root, optimizer=optimizer, scheduler=scheduler, scaler=scaler,
        step=step, epoch=epoch, strategy=strategy,
        save_optimizer=bool(getattr(ckpt, "save_optimizer", True)),
        save_scheduler=bool(getattr(ckpt, "save_scheduler", True)),
        capture_rng=True)
