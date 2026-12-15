# AI-MaaS - AI Model as a Service Platform
# Copyright (c) 2026 清如许 <solomonxu@163.com>
# SPDX-License-Identifier: Apache-2.0

"""训练状态检查点：保存/恢复、兼容降级与 manifest 识别。"""

from __future__ import annotations

import json
from pathlib import Path

import torch
from torch import nn

from model_trainer.training.state import (
    inspect_checkpoint_state,
    load_training_state,
    save_training_state,
)


def _mk():
    model = nn.Linear(4, 2)
    opt = torch.optim.AdamW(model.parameters(), lr=1e-3)
    sched = torch.optim.lr_scheduler.StepLR(opt, step_size=2, gamma=0.5)
    loss = model(torch.ones(1, 4)).sum()
    loss.backward()
    opt.step()
    sched.step()
    return model, opt, sched


def test_save_load_roundtrip(tmp_path: Path) -> None:
    model, opt, sched = _mk()
    meta = save_training_state(tmp_path, optimizer=opt, scheduler=sched, step=7, epoch=1.5,
                               strategy="unit")
    assert meta["checkpointKind"] == "custom-state"
    assert meta["hasOptimizer"] and meta["hasScheduler"]
    assert meta["resumeMode"] == "full"

    model2, opt2, sched2 = _mk()
    res = load_training_state(tmp_path, optimizer=opt2, scheduler=sched2)
    assert res.loaded and not res.weights_only
    assert res.step == 7 and res.epoch == 1.5
    assert opt2.state_dict()["param_groups"][0]["lr"] == opt.state_dict()["param_groups"][0]["lr"]
    assert sched2.last_epoch == sched.last_epoch
    assert sched2.get_last_lr() == sched.get_last_lr()


def test_mismatch_falls_back_to_weights(tmp_path: Path) -> None:
    _, opt, sched = _mk()
    save_training_state(tmp_path, optimizer=opt, scheduler=sched, step=3, strategy="unit")
    model = nn.Linear(4, 2)
    other = torch.optim.SGD(model.parameters(), lr=1e-2)
    res = load_training_state(tmp_path, optimizer=other)
    assert res.weights_only and not res.loaded
    assert "incompatible" in res.reason


def test_weights_only_metadata(tmp_path: Path) -> None:
    _, opt, _ = _mk()
    meta = save_training_state(tmp_path, optimizer=opt, step=2, save_optimizer=False)
    assert meta["hasOptimizer"] is False
    assert meta["resumeMode"] == "weights"


def test_inspect_hf_trainer_checkpoint(tmp_path: Path) -> None:
    (tmp_path / "optimizer.pt").write_bytes(b"x" * 10)
    (tmp_path / "scheduler.pt").write_bytes(b"y")
    (tmp_path / "rng_state.pth").write_bytes(b"z")
    meta = inspect_checkpoint_state(tmp_path)
    assert meta["checkpointKind"] == "hf-trainer"
    assert meta["resumeMode"] == "full"
    assert meta["hasOptimizer"] and meta["hasScheduler"] and meta["hasRngState"]
    assert meta["optimizerBytes"] == 10


def test_upload_manifest_includes_state(tmp_path: Path) -> None:
    from model_trainer.training.checkpoint import upload_checkpoint

    class _Storage:
        def __init__(self) -> None:
            self.objects: dict[str, bytes] = {}

        def upload(self, bucket, key, path) -> None:  # noqa: ANN001
            self.objects[key] = Path(path).read_bytes()

        def put_bytes(self, bucket, key, data) -> None:  # noqa: ANN001
            self.objects[key] = data

    ckpt = tmp_path / "checkpoint-9"
    ckpt.mkdir()
    (ckpt / "model.pt").write_bytes(b"m")
    _, opt, sched = _mk()
    save_training_state(ckpt, optimizer=opt, scheduler=sched, step=9, strategy="unit")
    storage = _Storage()
    upload_checkpoint(storage, "b", "out/job", ckpt, 9, device="cpu")
    manifest_key = "out/job/checkpoints/step_9/_checkpoint_manifest.json"
    manifest = json.loads(storage.objects[manifest_key].decode("utf-8"))
    assert manifest["checkpointKind"] == "custom-state"
    assert manifest["hasOptimizer"] is True
    assert manifest["resumeMode"] == "full"
    assert manifest["stateFormatVersion"] == 1


def test_custom_strategies_wired_to_training_state() -> None:
    root = Path(__file__).resolve().parents[2] / "src" / "model_trainer" / "training" / "strategies"
    names = ("qat_lora", "clip_contrastive", "distill_logit", "tts_lora",
             "colbert_late_interaction", "diffusers_lora", "grpo_rule",
             "tabular_train", "patchtst_train")
    for name in names:
        code = (root / f"{name}.py").read_text(encoding="utf-8")
        assert "load_state_for_ctx" in code, name
        assert "save_state_for_ctx" in code, name
