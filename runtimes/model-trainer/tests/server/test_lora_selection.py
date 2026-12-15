# AI-MaaS - AI Model as a Service Platform
# Copyright (c) 2026 清如许 <solomonxu@163.com>
# SPDX-License-Identifier: Apache-2.0

"""训练路径选择单测：依赖缺失回退 dry-run；依赖可用时走真实 LoRA（以桩替身验证）。"""

from __future__ import annotations

import asyncio

from maas_runtime.connector import TaskContext
from maas_runtime.protocol import RuntimeType
from model_trainer.server import handler as handler_mod
from model_trainer.server.handler import TrainTaskHandler
from model_trainer.training.runner import TrainArtifact, training_deps_available
from model_trainer.config.settings import TrainerSettings


class _FakeConnector:
    def __init__(self) -> None:
        self.results: list[dict] = []
        self.errors: list[tuple] = []
        self.progress: list[int] = []

    async def report_ack(self, task_id, accepted, reason=None):
        pass

    async def report_progress(self, task_id, phase, progress, **kw):
        self.progress.append(progress)

    async def report_result(self, task_id, status, **kw):
        self.results.append({"status": status, **kw})

    async def report_error(self, task_id, code, message, detail=None):
        self.errors.append((code, message))


class _FakeStorage:
    def __init__(self) -> None:
        self.objects: dict[str, bytes] = {}

    def ensure_bucket(self, bucket: str) -> None:
        pass

    def put_bytes(self, bucket: str, object_name: str, data: bytes, content_type="application/json") -> str:
        self.objects[f"{bucket}/{object_name}"] = data
        return f"s3://{bucket}/{object_name}"


def _ctx(task_id: str, backend: str) -> TaskContext:
    spec = {
        "baseModelUri": "s3://maas-models/base/x/",
        "datasetUri": "s3://maas-datasets/ds/y.jsonl",
        "method": "lora",
        "outputUri": "s3://maas-artifacts/training/tenant-0/1/",
        "backend": backend,
        "precision": "bf16",
        "hyperparams": {"lr": 0.0002, "epochs": 1},
    }
    return TaskContext(task_id=task_id, component=RuntimeType.MODEL_TRAINER, spec=spec,
                       timeout_seconds=60)


def test_deps_availability_returns_bool() -> None:
    assert isinstance(training_deps_available(), bool)


def test_missing_deps_fall_back_to_dry_run(monkeypatch) -> None:
    monkeypatch.setattr(handler_mod, "training_deps_available", lambda: False)

    async def scenario() -> None:
        connector = _FakeConnector()
        settings = TrainerSettings(dry_run_steps=2, dry_run_step_seconds=0.0, _env_file=None)
        handler = TrainTaskHandler(connector, settings, _FakeStorage())
        await handler.on_assign(_ctx("2001", "cpu"))
        await asyncio.sleep(0.05)
        assert connector.errors == []
        assert connector.results and connector.results[0]["status"] == "succeeded"
        metrics = connector.results[0].get("metrics") or {}
        assert metrics.get("dryRun") is True

    asyncio.run(scenario())


def test_deps_available_uses_real_trainer(monkeypatch) -> None:
    captured: dict = {}

    class _StubLoRA:
        def __init__(self, config, storage, work_dir, **kw):
            captured["config"] = config
            captured["work_dir"] = str(work_dir)

        def run(self, spec):
            return TrainArtifact(
                uri=spec.outputUri, checksum="abc", size_bytes=3,
                files=["adapter_model.safetensors", "adapter_config.json"],
                metrics={"dryRun": False, "mode": "cpu", "precision": "bf16",
                         "files": ["adapter_model.safetensors", "adapter_config.json"]})

    monkeypatch.setattr(handler_mod, "training_deps_available", lambda: True)
    monkeypatch.setattr(handler_mod, "LoRATrainer", _StubLoRA)

    async def scenario() -> None:
        connector = _FakeConnector()
        settings = TrainerSettings(_env_file=None, train_work_dir="/tmp/maas-train-test")
        handler = TrainTaskHandler(connector, settings, _FakeStorage())
        await handler.on_assign(_ctx("2002", "cpu"))
        await asyncio.sleep(0.05)
        assert connector.errors == []
        result = connector.results[0]
        assert result["status"] == "succeeded"
        assert result["metrics"]["dryRun"] is False
        assert "adapter_model.safetensors" in result["metrics"]["files"]
        assert captured["config"].device == "cpu"

    asyncio.run(scenario())


def test_node_status_tasks_reports_gpu_usage() -> None:
    """trainer 自上报：running 任务带 gpuIndex/vramUsedBytes/lastActiveAt。"""
    from model_trainer.server.handler import TrainTaskHandler

    handler = TrainTaskHandler.__new__(TrainTaskHandler)
    handler._running = {"t1": None}
    handler._task_meta = {"t1": {"gpuIndex": 0, "vramUsedBytes": 1024,
                                "lastActiveAt": "2026-09-29T00:00:00Z"}}
    usages = handler.node_status_tasks()
    assert len(usages) == 1
    assert usages[0].taskId == "t1"
    assert usages[0].gpuIndex == 0
    assert usages[0].vramUsedBytes == 1024
