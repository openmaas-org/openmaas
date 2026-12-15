# AI-MaaS - AI Model as a Service Platform
# Copyright (c) 2026 清如许 <solomonxu@163.com>
# SPDX-License-Identifier: Apache-2.0

"""共享控制内核单测：暂停/恢复、手动保存、周期保存、动态 lr、取消。"""

from __future__ import annotations

import json
import threading
from types import SimpleNamespace

from model_trainer.training.control import TrainControl


def _ctx(**kw):
    """构造最小上下文（bucket/base_prefix 为空 → 不触发真实上传）。"""
    base = dict(work=None, storage=None, bucket="", base_prefix="", main_process=True,
                config=SimpleNamespace(device="cpu"), checkpoint=None,
                cancel=None, save_event=None, freeze_event=None, control_file=None,
                save_and_exit=None, save_exit_file=None, hp_override_file=None)
    base.update(kw)
    return SimpleNamespace(**base)


def test_pause_blocks_until_resume(tmp_path) -> None:
    control = tmp_path / "control.json"
    control.write_text("paused", encoding="utf-8")
    ctx = _ctx(control_file=str(control))
    ctl = TrainControl.from_ctx(ctx)
    assert ctl.paused()
    t = threading.Thread(target=ctl.wait_if_paused, daemon=True)
    t.start()
    t.join(timeout=0.4)
    assert t.is_alive()                      # 暂停中阻塞
    control.write_text("resume", encoding="utf-8")
    t.join(timeout=2.0)
    assert not t.is_alive()                  # 恢复后退出阻塞


def test_tick_manual_save_and_periodic(tmp_path) -> None:
    ctx = _ctx()
    event = threading.Event()
    ctl = TrainControl(ctx=ctx, save_event=event, every_steps=2)
    assert ctl.tick(step=1).save is False
    d = ctl.tick(step=2)                     # 周期保存
    assert d.save and d.reason == "periodic" and not d.stop
    event.set()
    d = ctl.tick(step=3)                     # 手动保存（事件被消费）
    assert d.save and d.reason == "manual"
    assert ctl.tick(step=3).save is False


def test_tick_cancel_stops_and_saves() -> None:
    cancel = threading.Event()
    cancel.set()
    ctl = TrainControl(ctx=_ctx(), cancel=cancel)
    d = ctl.tick(step=5)
    assert d.stop and d.save and d.reason == "cancel"


def test_dynamic_lr_override(tmp_path) -> None:
    hp = tmp_path / "hp_override.json"
    hp.write_text(json.dumps({"learning_rate": 0.002}), encoding="utf-8")
    ctl = TrainControl(ctx=_ctx(hp_override_file=str(hp)))

    class _Opt:
        param_groups = [{"lr": 1e-4}]

    opt = _Opt()
    assert ctl.apply_lr(opt) is True
    assert opt.param_groups[0]["lr"] == 0.002
    assert ctl.apply_lr(opt) is False        # 已应用，无变化


def test_save_and_exit(tmp_path) -> None:
    sentinel = tmp_path / ".save_and_exit"
    ctl = TrainControl(ctx=_ctx(save_exit_file=str(sentinel)))
    assert ctl.tick(step=1).stop is False
    sentinel.write_text("1", encoding="utf-8")
    d = ctl.tick(step=2)
    assert d.stop and d.save and d.reason == "save-and-exit"


def test_save_writer_skips_without_prefix(tmp_path) -> None:
    ctx = _ctx(work=tmp_path)
    ctl = TrainControl.from_ctx(ctx)
    calls = []
    assert ctl.save(lambda d: calls.append(d), step=1, reason="manual") is False
    assert calls == []                       # 非 rank0/无 base_prefix 不上传


def test_save_uploads_with_prefix(tmp_path) -> None:
    """ctl.save：写目录 → 上传检查点（bucket/base_prefix 就绪时）。"""

    class _Storage:
        def __init__(self) -> None:
            self.uploaded: list[str] = []

        def upload(self, bucket, key, path) -> None:  # noqa: ANN001
            self.uploaded.append(key)

        def put_bytes(self, bucket, key, data) -> None:  # noqa: ANN001
            self.uploaded.append(key)

    storage = _Storage()
    ctx = _ctx(work=tmp_path, storage=storage, bucket="maas-artifacts",
               base_prefix="training/tenant-0/job1/")
    ctl = TrainControl.from_ctx(ctx)
    ok = ctl.save(lambda d: (d / "adapter_model.safetensors").write_bytes(b"x"),
                  step=3, epoch=1.0, reason="manual")
    assert ok is True
    assert any("checkpoints/step_3/adapter_model.safetensors" in k for k in storage.uploaded)


def test_manual_save_via_marker_file(tmp_path) -> None:
    """容器化：save_checkpoint 标记文件被消费一次并删除。"""
    marker = tmp_path / "save_checkpoint"
    marker.write_text("1", encoding="utf-8")
    ctl = TrainControl(ctx=_ctx(), save_ckpt_file=str(marker))
    assert ctl.take_manual_save() is True
    assert not marker.exists()
    assert ctl.take_manual_save() is False


def test_qos_preempt_requests_save_and_stop(tmp_path) -> None:
    calls = {"n": 0}

    def preempt() -> bool:
        calls["n"] += 1
        return True

    ctx = _ctx()
    ctl = TrainControl(ctx=ctx, qos_preempt=preempt)
    directives = ctl.tick(step=3)
    assert directives.stop is True
    assert directives.save is True
    assert directives.reason == "qos_preempt"
    assert calls["n"] == 1
