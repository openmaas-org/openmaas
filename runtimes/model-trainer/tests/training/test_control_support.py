# AI-MaaS - AI Model as a Service Platform
# Copyright (c) 2026 清如许 <solomonxu@163.com>
# SPDX-License-Identifier: Apache-2.0

"""共享控制适配层单测：HF 每步指令、检查点定位与上传。"""

from __future__ import annotations

import json
import threading
from types import SimpleNamespace

from model_trainer.training.control import TrainControl
from model_trainer.training.strategies import control_support


def _ctx(**kw):
    base = dict(work=None, storage=None, bucket="", base_prefix="", main_process=True,
                config=SimpleNamespace(device="cpu"), checkpoint=SimpleNamespace(keep=3),
                cancel=None, save_event=None, freeze_event=None, control_file=None,
                save_and_exit=None, save_exit_file=None, hp_override_file=None,
                log=lambda _m: None)
    base.update(kw)
    return SimpleNamespace(**base)


class _Control:
    """模拟 transformers TrainerControl。"""

    def __init__(self) -> None:
        self.should_save = False
        self.should_training_stop = False


class _Trainer:
    def __init__(self) -> None:
        self.optimizer = SimpleNamespace(param_groups=[{"lr": 1e-4}])
        self.lr_scheduler = SimpleNamespace(base_lrs=[1e-4])


def test_apply_hf_step_dynamic_lr(tmp_path) -> None:
    hp = tmp_path / "hp.json"
    hp.write_text(json.dumps({"learning_rate": 0.003}), encoding="utf-8")
    ctl = TrainControl(ctx=_ctx(hp_override_file=str(hp)))
    trainer = _Trainer()
    control = _Control()
    control_support.apply_hf_step(ctl, control, step=1, epoch=0.1, trainer=trainer)
    assert trainer.optimizer.param_groups[0]["lr"] == 0.003
    assert trainer.lr_scheduler.base_lrs == [0.003]


def test_apply_hf_step_cancel_requests_save_and_stop() -> None:
    cancel = threading.Event()
    cancel.set()
    ctl = TrainControl(ctx=_ctx(), cancel=cancel)
    control = _Control()
    control_support.apply_hf_step(ctl, control, step=2, epoch=0.2)
    assert control.should_save is True
    assert control.should_training_stop is True


def test_find_checkpoint_dir_prefers_exact_then_latest(tmp_path) -> None:
    (tmp_path / "checkpoint-2").mkdir()
    (tmp_path / "checkpoint-10").mkdir()
    assert control_support.find_checkpoint_dir(tmp_path, 2).name == "checkpoint-2"
    assert control_support.find_checkpoint_dir(tmp_path, 99).name == "checkpoint-10"


def test_upload_trainer_checkpoint(tmp_path) -> None:
    class _Storage:
        def __init__(self) -> None:
            self.uploaded: list[str] = []

        def upload(self, bucket, key, path) -> None:  # noqa: ANN001
            self.uploaded.append(key)

        def put_bytes(self, bucket, key, data) -> None:  # noqa: ANN001
            self.uploaded.append(key)

    storage = _Storage()
    output = tmp_path / "out"
    ckpt = output / "checkpoint-5"
    ckpt.mkdir(parents=True)
    (ckpt / "adapter_model.safetensors").write_bytes(b"x")
    ctx = _ctx(storage=storage, bucket="b", base_prefix="training/tenant-0/job/",
               checkpoint=SimpleNamespace(keep=0))
    ok = control_support.upload_trainer_checkpoint(ctx, output, step=5, epoch=1.0)
    assert ok is True
    assert any("checkpoints/step_5/adapter_model.safetensors" in k for k in storage.uploaded)
    assert any(k.endswith("checkpoints/latest.json") for k in storage.uploaded)
