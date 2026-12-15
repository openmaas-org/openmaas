# AI-MaaS - AI Model as a Service Platform
# Copyright (c) 2026 清如许 <solomonxu@163.com>
# SPDX-License-Identifier: Apache-2.0

"""保存并退出（save-and-exit）：信号事件 / 哨兵文件判定单测。"""

from __future__ import annotations

import threading
from pathlib import Path

from model_trainer.training.strategies.hf_peft import (
    apply_lr_override,
    freeze_requested,
    read_lr_override,
    save_exit_requested,
)


def test_none_means_not_requested() -> None:
    assert not save_exit_requested(None, None)


def test_signal_event_requests() -> None:
    event = threading.Event()
    assert not save_exit_requested(event, None)
    event.set()
    assert save_exit_requested(event, None)


def test_sentinel_file_requests(tmp_path: Path) -> None:
    sentinel = tmp_path / ".save_and_exit"
    assert not save_exit_requested(None, str(sentinel))
    sentinel.write_text("", encoding="utf-8")
    assert save_exit_requested(None, str(sentinel))


def test_freeze_from_event_and_control_file(tmp_path: Path) -> None:
    assert not freeze_requested(None, None)
    ev = threading.Event()
    ev.set()
    assert freeze_requested(ev, None)

    ctrl = tmp_path / "control.json"
    ctrl.write_text('{"paused": true}', encoding="utf-8")
    assert freeze_requested(None, str(ctrl))
    ctrl.write_text('{"paused": false}', encoding="utf-8")
    assert not freeze_requested(None, str(ctrl))
    # 纯文本标记（节点侧投递更简单）
    ctrl.write_text("paused", encoding="utf-8")
    assert freeze_requested(None, str(ctrl))
    ctrl.write_text("resume", encoding="utf-8")
    assert not freeze_requested(None, str(ctrl))


def test_read_lr_override(tmp_path: Path) -> None:
    path = tmp_path / "hp_override.json"
    assert read_lr_override(str(path)) is None            # 缺失
    path.write_text('{"learning_rate": 0.001}', encoding="utf-8")
    assert read_lr_override(str(path)) == 0.001
    path.write_text('{"lr": 0.002}', encoding="utf-8")
    assert read_lr_override(str(path)) == 0.002
    path.write_text("0.003", encoding="utf-8")   # 纯文本数值
    assert read_lr_override(str(path)) == 0.003
    path.write_text("not-a-number", encoding="utf-8")
    assert read_lr_override(str(path)) is None


def test_apply_lr_override() -> None:
    class _Opt:
        param_groups = [{"lr": 0.1}, {"lr": 0.1}]

    class _Sched:
        base_lrs = [0.1, 0.1]

    class _Trainer:
        optimizer = _Opt()
        lr_scheduler = _Sched()

    t = _Trainer()
    assert apply_lr_override(t, 0.05)
    assert all(g["lr"] == 0.05 for g in t.optimizer.param_groups)
    assert t.lr_scheduler.base_lrs == [0.05, 0.05]
