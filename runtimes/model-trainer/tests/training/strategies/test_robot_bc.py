# AI-MaaS - AI Model as a Service Platform
# Copyright (c) 2026 清如许 <solomonxu@163.com>
# SPDX-License-Identifier: Apache-2.0

"""机器人 BC：episode 切分、指标、模型与最小训练闭环。"""

from __future__ import annotations

from pathlib import Path
from types import SimpleNamespace

from model_trainer.config.recipes import resolve
from model_trainer.training.checkpoint import CheckpointConfig
from model_trainer.training.contracts import TrainContext
from model_trainer.training.strategies.robot_bc import (
    RobotBCStrategy,
    build_policy,
    compute_norm,
    regression_metrics,
    split_episodes,
)


def _records():
    return [
        {"id": f"ep{i}-{j}", "episode_id": f"ep{i}", "step": j,
         "state": [float(i), float(j)], "action": [float(i + j), float(j)],
         "image": None}
        for i in range(2) for j in range(4)
    ]


def test_episode_split_no_leakage():
    train, val = split_episodes(_records(), 0.5, 42)
    assert {r["episode_id"] for r in train}.isdisjoint({r["episode_id"] for r in val})
    assert train and val


def test_regression_metrics():
    m = regression_metrics([[1.0, 2.0]], [[1.5, 2.5]])
    assert m["actionMAE"] == 0.5
    assert m["actionMSE"] == 0.25


def test_norm_and_policy_shapes():
    import torch

    norm = compute_norm(_records())
    assert len(norm["stateMean"]) == 2
    model = build_policy(torch, 2, 2, 16, False)
    out = model(torch.zeros(3, 2))
    assert tuple(out.shape) == (3, 2)


def test_image_policy_forward(tmp_path):
    import torch
    from PIL import Image

    path = tmp_path / "frame.png"
    Image.new("RGB", (8, 8), (255, 0, 0)).save(path)
    model = build_policy(torch, 2, 2, 16, True)
    image = torch.zeros(1, 3, 16, 16)
    out = model(torch.zeros(1, 2), image)
    assert tuple(out.shape) == (1, 2)


def test_binding():
    b = resolve("robot-bc")
    assert (b.model_loader, b.dataset_loader, b.strategy) == (
        "robot-scratch", "robot", "robot-bc")


def test_minimal_training_smoke(tmp_path):
    records = _records()
    work = Path(tmp_path)
    config = SimpleNamespace(device="cpu", lr=1e-3, epochs=1, per_device_batch_size=2,
                             image_size=0, precision="fp32")
    spec = SimpleNamespace(hyperparams={"use_images": False, "hidden_size": 16,
                                        "eval_ratio": 0.5, "seed": 42,
                                        "weight_decay": 0.0},
                           outputUri="s3://bucket/out")
    ctx = TrainContext(
        config=config, spec=spec, storage=None, work=work, base_src="",
        texts=[], records=records, checkpoint=CheckpointConfig(),
        main_process=False)
    artifact = RobotBCStrategy().train(ctx)
    assert artifact.uri == ""
    assert artifact.files == []
