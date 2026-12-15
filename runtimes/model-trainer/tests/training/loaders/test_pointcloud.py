# AI-MaaS - AI Model as a Service Platform
# Copyright (c) 2026 清如许 <solomonxu@163.com>
# SPDX-License-Identifier: Apache-2.0

"""点云 loader / PointNet++ 单测。"""

from __future__ import annotations

import json

import pytest

from model_trainer.training.loaders.dataset_pointcloud import (
    bundle_records,
    collect,
    parse_manifest,
    scan_dirs,
)
from model_trainer.config.recipes import resolve


def _write_bundle(root, split="train", n=6, points=32, dim=2):
    import numpy as np  # noqa: PLC0415

    root.mkdir(parents=True, exist_ok=True)
    np.save(root / f"X_{split}.npy", np.random.rand(n, points, dim).astype("float32"))
    np.save(root / f"y_{split}.npy", np.arange(n) % 3)


def test_bundle_records(tmp_path) -> None:
    _write_bundle(tmp_path, "train", n=5)
    _write_bundle(tmp_path, "test", n=2)
    recs = bundle_records(tmp_path)
    assert len(recs) == 7
    assert recs[0]["dim"] == 2 and recs[0]["label"] == "0"
    assert len(bundle_records(tmp_path, split="test")) == 2


def test_manifest_and_dirs(tmp_path) -> None:
    import numpy as np  # noqa: PLC0415

    (tmp_path / "chair").mkdir()
    np.save(tmp_path / "chair" / "a.npy", np.random.rand(16, 3))
    (tmp_path / "m.jsonl").write_text(
        json.dumps({"points": "chair/a.npy", "label": "chair"}) + "\n", encoding="utf-8")
    recs = parse_manifest(tmp_path / "m.jsonl", tmp_path)
    assert len(recs) == 1 and recs[0]["label"] == "chair"
    assert len(scan_dirs(tmp_path)) == 1


def test_parquet_materialize(tmp_path) -> None:
    pytest.importorskip("pyarrow")
    import numpy as np  # noqa: PLC0415
    import pyarrow as pa  # noqa: PLC0415
    import pyarrow.parquet as pq  # noqa: PLC0415

    pts = [[[0.0, 0.0, 0.0], [1.0, 1.0, 1.0]]] * 4
    table = pa.table({"inputs": pts, "label": [0, 1, 0, 1]})
    pq.write_table(table, tmp_path / "train-00000-of-00001.parquet")
    recs = collect(tmp_path, tmp_path / "work")
    assert len(recs) == 4 and recs[0]["dim"] == 3
    assert (tmp_path / "work" / "pointcloud_npy" / "X_train.npy").exists()


def test_model_forward_and_metrics() -> None:
    torch = pytest.importorskip("torch")
    from model_trainer.training.strategies.pointnet2_class import (
        accuracy_and_f1,
        build_model,
        farthest_point_sample,
    )

    idx = farthest_point_sample(torch, torch.rand(1, 64, 3), 8)
    assert tuple(idx.shape) == (1, 8)
    model = build_model(torch, 4)
    out = model(torch.rand(1, 128, 3))
    assert tuple(out.shape) == (1, 4)
    m = accuracy_and_f1(torch, [0, 1, 1], [0, 1, 0], 2)
    assert m["accuracy"] == pytest.approx(2 / 3, abs=1e-6)
    assert 0.0 <= m["macroF1"] <= 1.0


def test_binding() -> None:
    b = resolve("pointcloud-classification")
    assert (b.model_loader, b.dataset_loader, b.strategy) == (
        "pointcloud-scratch", "pointcloud", "pointnet2-class")


def test_scratch_loader_registered_instance() -> None:
    """回归：MODEL_LOADER 必须注册实例（否则 prepare(self) 缺参）。"""
    from model_trainer.config.registry import MODEL_LOADER, get, load_builtin

    load_builtin()
    loader = get(MODEL_LOADER, "pointcloud-scratch")
    assert not isinstance(loader, type)
    assert hasattr(loader, "prepare")
