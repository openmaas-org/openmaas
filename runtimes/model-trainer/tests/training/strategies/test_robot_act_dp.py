# AI-MaaS - AI Model as a Service Platform
# Copyright (c) 2026 清如许 <solomonxu@163.com>
# SPDX-License-Identifier: Apache-2.0

"""ACT / Diffusion Policy：配方、模型 shape 与最小训练闭环。"""

from __future__ import annotations

from pathlib import Path
from types import SimpleNamespace

import pytest

from model_trainer.config.recipes import resolve
from model_trainer.training.checkpoint import CheckpointConfig
from model_trainer.training.contracts import TrainContext
from model_trainer.training.strategies.robot_act import RobotACTStrategy, build_act
from model_trainer.training.strategies.robot_diffusion import (
    RobotDiffusionStrategy,
    build_diffusion_policy,
)


def _records():
    return [
        {"id": f"ep{i}-{j}", "episode_id": f"ep{i}", "step": j,
         "state": [float(i), float(j)], "action": [float(i + j), float(j)],
         "image": None}
        for i in range(2) for j in range(6)
    ]


def _ctx(tmp_path, hyper):
    config = SimpleNamespace(device="cpu", lr=1e-3, epochs=1, per_device_batch_size=2,
                             image_size=0, precision="fp32")
    spec = SimpleNamespace(hyperparams=hyper, outputUri="s3://bucket/out")
    return TrainContext(
        config=config, spec=spec, storage=None, work=Path(tmp_path), base_src="",
        texts=[], records=_records(), checkpoint=CheckpointConfig(),
        main_process=False)


def test_bindings():
    act = resolve("robot-act")
    dp = resolve("robot-diffusion-policy")
    assert (act.model_loader, act.dataset_loader, act.strategy) == (
        "robot-scratch", "robot", "robot-act")
    assert (dp.model_loader, dp.dataset_loader, dp.strategy) == (
        "robot-scratch", "robot", "robot-diffusion-policy")


def test_act_forward_and_smoke(tmp_path):
    import torch

    model = build_act(torch, 2, 2, 8, 4, 2, 1, False)
    out = model(torch.zeros(3, 2))
    assert tuple(out.shape) == (3, 4, 2)
    artifact = RobotACTStrategy().train(_ctx(tmp_path, {
        "use_images": False, "hidden_size": 8, "n_heads": 2, "n_layers": 1,
        "chunk_size": 4, "eval_ratio": 0.5, "seed": 42, "weight_decay": 0.0}))
    assert artifact.uri == ""


def test_diffusion_forward_and_smoke(tmp_path):
    import torch

    model = build_diffusion_policy(torch, 2, 2, 8, 4, False)
    out = model(torch.zeros(3, 4, 2), torch.zeros(3, dtype=torch.long), torch.zeros(3, 2))
    assert tuple(out.shape) == (3, 4, 2)
    artifact = RobotDiffusionStrategy().train(_ctx(tmp_path, {
        "use_images": False, "hidden_size": 8, "horizon": 4,
        "diffusion_steps": 4, "eval_steps": 2, "eval_ratio": 0.5, "seed": 42,
        "weight_decay": 0.0}))
    assert artifact.uri == ""
