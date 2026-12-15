# AI-MaaS - AI Model as a Service Platform
# Copyright (c) 2026 清如许 <solomonxu@163.com>
# SPDX-License-Identifier: Apache-2.0

"""训练控制共享内核：暂停(就地冻结)/恢复、手动保存检查点、保存并退出、周期检查点、动态学习率。

背景：控制面（training-service → WS `CONFIG_UPDATE`/`TASK_CANCEL`、node-service → 容器内
``/tmp/maas-train/control.json|hp_override.json``）已具备下发能力；但此前仅 HF 路径（``hf_peft``）
私有实现消费，自定义训练循环策略完全不响应。此处抽出统一内核：

- 原语：{@link save_exit_requested} / {@link freeze_requested} / {@link read_lr_override} /
  {@link apply_lr_override}（由 ``hf_peft`` 迁出，保持同名以兼容既有单测）；
- {@link TrainControl}：策略在每步调用 {@link TrainControl.tick}，即可获得
  **取消→停止、暂停→阻塞等待、手动保存、周期保存、动态 lr、统一日志（[CTL] …）**；
- {@link TrainControl.save}：统一“写产物目录 → 上传检查点 → 保留策略”的落盘流程。
"""

from __future__ import annotations

import json
import logging
import os
import time
from dataclasses import dataclass
from pathlib import Path
from typing import Any, Callable

from model_trainer.training.checkpoint import prune_checkpoints, upload_checkpoint

logger = logging.getLogger(__name__)

_FREEZE_TOKENS = {"true", "1", "yes", "on", "pause", "paused", "freeze", "frozen"}

# 手动保存检查点标记文件（容器化：node-service 写入、运行时按步消费后删除）
_SAVE_CKPT_MARKER = "/tmp/maas-train/save_checkpoint"


def _read_text(path: str | None) -> str | None:
    """读取小文本文件（不存在/失败返回 None）。"""
    if not path:
        return None
    try:
        return Path(path).read_text(encoding="utf-8").strip()
    except Exception:  # noqa: BLE001
        return None


def save_exit_requested(event: Any, path: str | None) -> bool:
    """是否请求「保存并退出」（信号事件已置位，或哨兵文件存在）。"""
    if event is not None and hasattr(event, "is_set") and event.is_set():
        return True
    return bool(path) and Path(path).exists()


def freeze_requested(event: Any, path: str | None) -> bool:
    """是否请求就地冻结（SIGUSR2 事件置位，或控制文件）。

    控制文件兼容 JSON（``{"paused": true}``）与纯文本标记（``paused``/``resume``）。
    """
    if event is not None and hasattr(event, "is_set") and event.is_set():
        return True
    text = _read_text(path)
    if text is None or text == "":
        return False
    if text.startswith("{"):
        try:
            return bool(json.loads(text).get("paused"))
        except Exception:  # noqa: BLE001
            return False
    return text.lower() in _FREEZE_TOKENS


def read_lr_override(path: str | None) -> float | None:
    """读取学习率覆盖：JSON（``{"learning_rate"|"lr": x}``）或纯文本数值；无/非法 None。"""
    text = _read_text(path)
    if text is None or text == "":
        return None
    if text.startswith("{"):
        try:
            data = json.loads(text)
            lr = data.get("learning_rate", data.get("lr"))
            return float(lr) if lr is not None else None
        except Exception:  # noqa: BLE001
            return None
    try:
        return float(text)
    except ValueError:
        return None


def apply_lr_override(optimizer: Any, lr: float) -> bool:
    """把学习率应用到 optimizer（及 scheduler.base_lrs）；成功返回 True。"""
    if optimizer is None:
        return False
    try:
        for group in optimizer.param_groups:
            group["lr"] = lr
    except Exception:  # noqa: BLE001
        return False
    return True


@dataclass
class ControlDirectives:
    """一次 {@link TrainControl.tick} 的结果。"""

    stop: bool = False
    save: bool = False
    reason: str = ""


class TrainControl:
    """训练控制内核（由策略在每步调用）。"""

    def __init__(self, *, ctx: Any = None, cancel: Any = None, save_event: Any = None,
                 freeze_event: Any = None, control_file: str | None = None,
                 save_and_exit: Any = None, save_exit_file: str | None = None,
                 hp_override_file: str | None = None, save_ckpt_file: str | None = None,
                 every_steps: int = 0,
                 every_epochs: int = 0, keep: int = 0, log: Callable[[str], None] | None = None,
                 poll_seconds: float = 0.5,
                 qos_preempt: Callable[[], bool] | None = None) -> None:
        self._ctx = ctx
        self.cancel = cancel if cancel is not None else getattr(ctx, "cancel", None)
        self.save_event = save_event if save_event is not None else getattr(ctx, "save_event", None)
        self.freeze_event = freeze_event if freeze_event is not None else getattr(ctx, "freeze_event", None)
        self.control_file = control_file or getattr(ctx, "control_file", None)
        self.save_and_exit = save_and_exit if save_and_exit is not None else getattr(ctx, "save_and_exit", None)
        self.save_exit_file = save_exit_file or getattr(ctx, "save_exit_file", None)
        self.hp_override_file = hp_override_file or getattr(ctx, "hp_override_file", None)
        self.save_ckpt_file = save_ckpt_file or os.environ.get("MAAS_TRAIN_SAVE_CKPT_FILE",
                                                               _SAVE_CKPT_MARKER)
        self.every_steps = int(every_steps)
        self.every_epochs = int(every_epochs)
        self.keep = int(keep or getattr(getattr(ctx, "checkpoint", None), "keep", 0) or 0)
        self._log = log or getattr(ctx, "log", None) or (lambda _m: None)
        self._poll = poll_seconds
        self._paused = False
        self._lr_applied: float | None = None
        self.qos_preempt = qos_preempt if qos_preempt is not None else getattr(ctx, "qos_preempt", None)

    @classmethod
    def from_ctx(cls, ctx: Any, *, log: Callable[[str], None] | None = None) -> "TrainControl":
        """由训练上下文构建（读取 ``ctx.checkpoint`` 的 everySteps/everyEpochs/keep）。"""
        ckpt = getattr(ctx, "checkpoint", None)
        return cls(ctx=ctx, log=log or getattr(ctx, "log", None),
                   every_steps=int(getattr(ckpt, "every_steps", 0) or 0),
                   every_epochs=int(getattr(ckpt, "every_epochs", 0) or 0),
                   keep=int(getattr(ckpt, "keep", 0) or 0),
                   qos_preempt=getattr(ctx, "qos_preempt", None))

    def log(self, message: str) -> None:
        """输出控制日志（带 [CTL] 前缀，前端可见）。"""
        try:
            self._log(f"[CTL] {message}")
        except Exception:  # noqa: BLE001
            pass

    # ---- 原语 ----
    def cancelled(self) -> bool:
        """是否收到取消（TASK_CANCEL / SIGTERM）。"""
        return self.cancel is not None and self.cancel.is_set()

    def exit_requested(self) -> bool:
        """是否请求保存并退出。"""
        return save_exit_requested(self.save_and_exit, self.save_exit_file)

    def paused(self) -> bool:
        """当前是否处于暂停（冻结）。"""
        return freeze_requested(self.freeze_event, self.control_file)

    def take_manual_save(self) -> bool:
        """消费一次手动保存请求（进程内事件或标记文件；标记文件消费后删除）。"""
        if self.save_event is not None and self.save_event.is_set():
            self.save_event.clear()
            return True
        marker = getattr(self, "save_ckpt_file", None) or _SAVE_CKPT_MARKER
        if Path(marker).exists():
            try:
                Path(marker).unlink()
            except Exception:  # noqa: BLE001 - 删除失败不阻断
                pass
            return True
        return False

    def lr_override(self) -> float | None:
        """读取动态学习率覆盖（无变化返回 None）。"""
        lr = read_lr_override(self.hp_override_file)
        if lr is None or lr == self._lr_applied:
            return None
        return lr

    def apply_lr(self, optimizer: Any) -> bool:
        """应用动态学习率覆盖（有变化时）。"""
        lr = self.lr_override()
        if lr is None:
            return False
        if apply_lr_override(optimizer, lr):
            self._lr_applied = lr
            self.log(f"动态学习率覆盖 lr={lr}")
            return True
        return False

    def mark_lr(self, lr: float) -> None:
        """记录已应用的学习率（供外部自定义应用器使用）。"""
        self._lr_applied = lr

    def periodic_due(self, step: int, epoch: float) -> bool:
        """是否达到周期检查点（everySteps 优先）。"""
        if self.every_steps > 0 and step > 0 and step % self.every_steps == 0:
            return True
        if self.every_epochs > 0 and epoch > 0 and float(epoch).is_integer():
            return int(epoch) % self.every_epochs == 0
        return False

    # ---- 主入口 ----
    def wait_if_paused(self) -> None:
        """暂停时阻塞等待恢复（就地冻结；期间持续日志与心跳）。"""
        if not self.paused():
            return
        self.log("已暂停（就地冻结，显存保持；下发 resume 后继续）")
        self._paused = True
        while self.paused():
            if self.cancelled():
                self.log("暂停期间收到取消，退出等待")
                break
            time.sleep(self._poll)
        if self._paused:
            self.log("已恢复训练")
            self._paused = False

    def tick(self, *, step: int = 0, epoch: float = 0.0, optimizer: Any = None) -> ControlDirectives:
        """每步调用：处理暂停/lr/停止/保存，返回指令（stop/save/reason）。"""
        self.wait_if_paused()
        if optimizer is not None:
            self.apply_lr(optimizer)
        if self.exit_requested():
            self.log(f"收到保存并退出请求 step={step}")
            return ControlDirectives(stop=True, save=True, reason="save-and-exit")
        if self.cancelled():
            self.log(f"收到取消/停止请求 step={step}（停止并保存检查点）")
            return ControlDirectives(stop=True, save=True, reason="cancel")
        if self.qos_preempt is not None:
            try:
                if self.qos_preempt():
                    self.log(f"QOS 抢占：保存检查点并退出 step={step}")
                    return ControlDirectives(stop=True, save=True, reason="qos_preempt")
            except Exception:  # noqa: BLE001 - QOS 查询失败不能阻断训练
                logger.debug("[CTL] qos preempt check failed", exc_info=True)
        if self.take_manual_save():
            self.log(f"收到手动保存检查点请求 step={step}")
            return ControlDirectives(save=True, reason="manual")
        if self.periodic_due(step, epoch):
            return ControlDirectives(save=True, reason="periodic")
        return ControlDirectives()

    def _report_saved(self, ctx: Any, ckpt_dir: Path, prefix: str, step: int,
                      epoch: float) -> None:
        """上报检查点元数据（供服务端落库；失败不影响训练）。"""
        reporter = getattr(ctx, "checkpoint_report", None)
        if reporter is None:
            return
        try:
            files = [p for p in ckpt_dir.rglob("*") if p.is_file()]
            # manifest 由 upload_checkpoint 仅写 MinIO；此处本地重建（含文件清单与校验和）
            from model_trainer.training.checkpoint import sha256_of_dir  # noqa: PLC0415
            from model_trainer.training.state import inspect_checkpoint_state  # noqa: PLC0415

            checksum = sha256_of_dir(ckpt_dir)
            manifest = json.dumps({
                "step": step, "epoch": epoch, "device": ctx.config.device,
                "sha256": checksum,
                "files": sorted(p.relative_to(ckpt_dir).as_posix() for p in files),
                **inspect_checkpoint_state(ckpt_dir),
            }, ensure_ascii=False)
            reporter(step=step, epoch=epoch,
                     uri=f"s3://{ctx.bucket}/{prefix.rstrip('/')}/",
                     sizeBytes=sum(p.stat().st_size for p in files),
                     fileCount=len(files), checksum=checksum,
                     device=ctx.config.device, manifest=manifest)
        except Exception as ex:  # noqa: BLE001 - 上报失败不阻断
            logger.warning("[CTL] checkpoint report failed step=%s: %s", step, ex)

    def save(self, writer: Callable[[Path], None], *, step: int, epoch: float = 0.0,
             reason: str = "") -> bool:
        """统一检查点落盘：写目录 → 上传 → 保留策略；失败不阻断训练。"""
        ctx = self._ctx
        if ctx is None or not getattr(ctx, "main_process", True) or not getattr(ctx, "base_prefix", ""):
            return False
        ckpt_dir = Path(ctx.work) / f"checkpoint-{step}"
        try:
            ckpt_dir.mkdir(parents=True, exist_ok=True)
            writer(ckpt_dir)
            prefix = upload_checkpoint(ctx.storage, ctx.bucket, ctx.base_prefix, ckpt_dir, step,
                                       device=ctx.config.device, epoch=epoch)
            removed = prune_checkpoints(ctx.storage, ctx.bucket, ctx.base_prefix, self.keep) \
                if self.keep > 0 else 0
            self.log(f"已保存检查点 step={step} reason={reason or 'manual'}"
                     + (f"（清理旧检查点 {removed} 个文件）" if removed else ""))
            self._report_saved(ctx, ckpt_dir, prefix, step, epoch)
            return True
        except Exception as ex:  # noqa: BLE001 - 保存失败不阻断训练
            logger.warning("[CTL] checkpoint save failed step=%s: %s", step, ex)
            return False


def apply_hf_directives(ctl: TrainControl, control: Any, *, step: int, epoch: float = 0.0,
                        optimizer: Any = None) -> None:
    """HF Trainer 回调适配：把内核指令映射为 ``control.should_save/should_training_stop``。"""
    directives = ctl.tick(step=step, epoch=epoch, optimizer=optimizer)
    if directives.save:
        control.should_save = True
    if directives.stop:
        control.should_training_stop = True
