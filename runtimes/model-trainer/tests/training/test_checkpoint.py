# AI-MaaS - AI Model as a Service Platform
# Copyright (c) 2026 清如许 <solomonxu@163.com>
# SPDX-License-Identifier: Apache-2.0

"""检查点配置解析、step 解析与 latest 指针恢复单测。"""

from __future__ import annotations

from pathlib import Path

from model_trainer.training.checkpoint import (
    CheckpointConfig,
    checkpoint_step,
    read_latest_pointer,
    resolve_resume,
    upload_checkpoint,
)


class _Store:
    """最小 MinIO 替身：内存对象 + 目录下载。"""

    def __init__(self) -> None:
        self.objs: dict[str, bytes] = {}

    def put_bytes(self, bucket: str, key: str, data: bytes, **_kw) -> None:
        self.objs[key] = data

    def get_bytes(self, bucket: str, key: str, offset: int = 0, **_kw) -> bytes:
        if key not in self.objs:
            raise KeyError(key)
        return self.objs[key][offset:]

    def upload(self, bucket: str, key: str, path: Path, **_kw) -> None:
        self.objs[key] = Path(path).read_bytes()

    def list_objects(self, bucket: str, prefix: str) -> list[str]:
        return [k for k in self.objs if k.startswith(prefix)]

    def download_prefix(self, bucket: str, prefix: str, dest: Path) -> list[str]:
        base = Path(dest)
        base.mkdir(parents=True, exist_ok=True)
        names: list[str] = []
        for key, data in self.objs.items():
            if not key.startswith(prefix):
                continue
            rel = key[len(prefix):]
            target = base / rel
            target.parent.mkdir(parents=True, exist_ok=True)
            target.write_bytes(data)
            names.append(rel)
        return names


def test_checkpoint_config_from_spec() -> None:
    cfg = CheckpointConfig.from_spec({"everySteps": 500, "keep": 5})
    assert cfg.every_steps == 500 and cfg.keep == 5 and cfg.enabled
    assert CheckpointConfig.from_spec(None).keep == 3
    assert not CheckpointConfig.from_spec({"everySteps": 0, "everyEpochs": 0}).enabled
    assert CheckpointConfig.from_spec({"everyEpochs": 1}).enabled


def test_checkpoint_config_state_flags() -> None:
    cfg = CheckpointConfig.from_spec({"everySteps": 10, "saveOptimizer": False,
                                      "saveScheduler": "false", "resumeMode": "weights"})
    assert cfg.save_optimizer is False
    assert cfg.save_scheduler is False
    assert cfg.resume_mode == "weights"


def test_checkpoint_step_parse() -> None:
    assert checkpoint_step("checkpoint-500") == 500
    assert checkpoint_step("checkpoint-1000") == 1000
    assert checkpoint_step("adapter") == 0


def test_upload_writes_latest_pointer_and_resume_reads_it(tmp_path: Path) -> None:
    store = _Store()
    local = tmp_path / "checkpoint-5"
    local.mkdir()
    (local / "adapter_model.bin").write_bytes(b"weights")

    upload_checkpoint(store, "b", "out/job1", local, 5, device="cpu", epoch=1.0)

    ptr = read_latest_pointer(store, "b", "out/job1")
    assert ptr is not None and ptr["step"] == 5 and ptr["prefix"].endswith("step_5")

    dest = tmp_path / "resume"
    resolved = resolve_resume(store, "b", "out/job1", "latest", dest)
    assert resolved is not None and resolved.name == "step_5"
    assert (resolved / "adapter_model.bin").read_bytes() == b"weights"


def test_resume_falls_back_when_pointer_missing(tmp_path: Path) -> None:
    store = _Store()
    assert read_latest_pointer(store, "b", "out/none") is None
    assert resolve_resume(store, "b", "out/none", "latest", tmp_path / "r") is None
