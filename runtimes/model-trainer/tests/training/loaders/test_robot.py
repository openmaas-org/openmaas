# AI-MaaS - AI Model as a Service Platform
# Copyright (c) 2026 清如许 <solomonxu@163.com>
# SPDX-License-Identifier: Apache-2.0

"""机器人数据加载：维度、episode 采样与图像路径。"""

from __future__ import annotations

import json

from model_trainer.training.loaders.dataset_robot import RobotDatasetLoader, collect
from model_trainer.training.sampling import SamplingConfig


def _write(path, rows):
    path.write_text("\n".join(json.dumps(r) for r in rows) + "\n", encoding="utf-8")


def _rows(episode: str, base: float):
    return [
        {"episode_id": episode, "step": i, "state": [base + i, 0.0],
         "action": [base, i], "image": "frame.jpg"}
        for i in range(3)
    ]


def test_collect_robot_rows(tmp_path):
    (tmp_path / "frame.jpg").write_bytes(b"fake")
    _write(tmp_path / "demo.jsonl", _rows("ep-1", 0.0) + _rows("ep-2", 1.0))
    rows, info = collect(tmp_path)
    assert len(rows) == 6
    assert info["episodes"] == 2
    assert info["stateDim"] == 2 and info["actionDim"] == 2
    assert info["hasImages"] is True
    assert rows[0]["image"].endswith("frame.jpg")


def test_episode_sampling_keeps_episode_whole(tmp_path):
    _write(tmp_path / "demo.jsonl", _rows("ep-1", 0.0) + _rows("ep-2", 1.0))
    loader = RobotDatasetLoader()
    rows, info = loader.load_records(
        uri=str(tmp_path), storage=None, work=tmp_path / "work",
        sampling=SamplingConfig(enabled=True, mode="count", count=1, seed=1),
        max_samples=0, stream_threshold=0)
    assert info["sampledEpisodes"] == 1
    assert {r["episode_id"] for r in rows} in ({"ep-1"}, {"ep-2"})
    assert len(rows) == 3


def test_dimension_mismatch_rejected(tmp_path):
    rows = _rows("ep-1", 0.0)
    rows[1]["state"] = [1.0]
    _write(tmp_path / "demo.jsonl", rows)
    try:
        collect(tmp_path)
    except ValueError as ex:
        assert "维度不一致" in str(ex)
    else:  # pragma: no cover
        raise AssertionError("expected ValueError")


def test_lerobot_v2_parquet(tmp_path):
    import pyarrow as pa
    import pyarrow.parquet as pq

    meta = tmp_path / "meta"
    meta.mkdir()
    (meta / "info.json").write_text(json.dumps({
        "fps": 10,
        "features": {
            "observation.state": {"dtype": "float32", "shape": [2]},
            "action": {"dtype": "float32", "shape": [2]},
        },
    }), encoding="utf-8")
    (meta / "tasks.jsonl").write_text(
        json.dumps({"task_index": 0, "task": "move"}) + "\n", encoding="utf-8")
    data = tmp_path / "data" / "chunk-000"
    data.mkdir(parents=True)
    rows = [{"episode_index": 0, "frame_index": i, "task_index": 0,
             "observation.state": [float(i), 0.0], "action": [float(i), 1.0]}
            for i in range(3)]
    pq.write_table(pa.Table.from_pylist(rows), data / "episode_000000.parquet")
    parsed, info = collect(tmp_path, tmp_path / "work")
    assert info["format"] == "lerobot-v2"
    assert info["episodes"] == 1
    assert len(parsed) == 3
    assert parsed[0]["language"] == "move"
    assert parsed[0]["image"] is None
