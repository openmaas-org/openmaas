# AI-MaaS - AI Model as a Service Platform
# Copyright (c) 2026 清如许 <solomonxu@163.com>
# SPDX-License-Identifier: Apache-2.0

"""ImageGenTaskHandler 单测：ACK/进度/结果/取消/错误。"""

from __future__ import annotations

import asyncio
import threading
import time
from types import SimpleNamespace
from pathlib import Path
from typing import Any

import pytest
from PIL import Image

from maas_runtime.connector import TaskContext
from maas_runtime.protocol import ErrorCode, RuntimeType
from imagegen_worker.engine import (
    EngineHostOOM,
    EngineOOM,
    GenerationRequest,
    GenerationResult,
)
from imagegen_worker.handler import (
    AssetLocalizer,
    ImageGenTaskHandler,
    _ensure_gpu_capacity,
    _ensure_host_capacity,
    _path_bytes,
)
from imagegen_worker.output import OutputInfo
from imagegen_worker.settings import ImageGenSettings

_BASE_SPEC: dict[str, Any] = {
    "modelId": "sdxl-base-1.0",
    "baseModelUri": "s3://maas-models/base/sdxl/",
    "baseDigest": "sha256:base",
    "prompt": "a private prompt that must not be logged",
    "width": 1024,
    "height": 1024,
    "steps": 30,
    "cfg": 7.0,
    "scheduler": "euler",
    "outputBucket": "maas-models",
    "outputPrefix": "images/1/",
}


class FakeConnector:
    def __init__(self) -> None:
        self.calls: list[tuple[str, Any]] = []

    async def report_ack(self, task_id, accepted, reason=None):
        self.calls.append(("ack", (task_id, accepted, reason)))

    async def report_progress(self, task_id, phase, progress, **kwargs):
        self.calls.append(("progress", (task_id, phase, progress)))

    async def report_snapshot(self, task_id, **kwargs):
        self.calls.append(("snapshot", (task_id, kwargs)))

    async def report_result(self, task_id, status, **kwargs):
        self.calls.append(("result", (task_id, status, kwargs)))

    async def report_error(self, task_id, code, message, detail=None):
        self.calls.append(("error", (task_id, code, message, detail)))

    async def refresh_capabilities(self):
        self.calls.append(("refresh", None))


class FakeLocalizer:
    def __init__(self) -> None:
        self.cache = None
        self.base_calls: list[tuple[str, str]] = []
        self.adapter_calls: list[tuple[str, str, str]] = []
        self.condition_calls: list[tuple[str, str | None]] = []
        self.condition_path = Path("/tmp/condition.png")

    def base(self, uri: str, digest: str) -> Path:
        self.base_calls.append((uri, digest))
        return Path("/tmp/base")

    def adapter(self, uri: str, base_digest: str, adapter_digest: str) -> Path:
        self.adapter_calls.append((uri, base_digest, adapter_digest))
        return Path("/tmp/lora")

    def condition(self, uri: str, digest: str | None) -> Path:
        self.condition_calls.append((uri, digest))
        return self.condition_path


class FakeCache:
    def __init__(self) -> None:
        self.acquired: list[str] = []
        self.released: list[str] = []

    def acquire_lease(self, path, owner, **kwargs):
        self.acquired.append(str(path))

    def renew_lease(self, path, owner, **kwargs):
        self.acquired.append(str(path))

    def release_lease(self, path, owner):
        self.released.append(str(path))


class FakeMetrics:
    """记录 worker 指标的最小替身。"""

    def __init__(self) -> None:
        self.idle: float | None = None
        self.memory: tuple[int, int] | None = None

    def set_idle(self, seconds: float, model_id: str | None = None) -> None:
        self.idle = seconds

    def set_memory(self, allocated: int, reserved: int, source: str = "") -> None:
        self.memory = (allocated, reserved)


class FakeGpuLeaseClient:
    """记录 residency 租约申请/续租/释放。"""

    def __init__(self) -> None:
        self.acquired: list[tuple[str, int, str]] = []
        self.released: list[tuple[str, str, int | None]] = []
        self.heartbeats = 0

    def acquire(self, task_id: str, required_mb: int, runtime_type: str,
                priority: int = 50, ttl_seconds: int = 900,
                lease_type: str = "TASK"):
        self.acquired.append((task_id, required_mb, lease_type))
        return SimpleNamespace(id=f"lease-{len(self.acquired)}", fencing_token="token")

    def release(self, lease, reason: str, observed_released_mb: int | None = None) -> None:
        self.released.append((getattr(lease, "id", ""), reason, observed_released_mb))

    def heartbeat(self, lease, ttl_seconds: int = 900) -> None:
        self.heartbeats += 1

    def report_task_context(self, payload: dict) -> None:
        """QoS 让出/恢复上下文；测试只记录不校验。"""
        self.contexts = getattr(self, "contexts", [])
        self.contexts.append(payload)


class FakeOutputWriter:
    def write(self, task_id: str, prefix: str, bucket: str, data: bytes) -> OutputInfo:
        key = f"{prefix.rstrip('/')}/{task_id}.png".lstrip("/")
        return OutputInfo(bucket, key, f"s3://{bucket}/{key}", len(data), "sha256:test")

    def write_snapshot(self, task_id: str, prefix: str, bucket: str, step: int,
                       data: bytes) -> OutputInfo:
        key = f"{prefix.rstrip('/')}/snapshots/step-{step:04d}.png".lstrip("/")
        return OutputInfo(bucket, key, f"s3://{bucket}/{key}", len(data), "sha256:snapshot")


class FakeEngine:
    def __init__(self) -> None:
        self.ready = False
        self.schedulers = ("euler",)
        self.loaded_base: str | None = None
        self.loaded_lora: str | None = None
        self.load_calls = 0
        self.lora_calls = 0
        self.generate_started = threading.Event()
        self.generate_release = threading.Event()
        self.requests: list[GenerationRequest] = []
        self.raise_oom = False
        self.raise_raw_oom = False
        self.cancelled_observed = False

    def load(self, base_path) -> None:
        self.loaded_base = str(base_path)
        self.load_calls += 1
        self.ready = True

    def load_lora(self, adapter_path) -> None:
        self.loaded_lora = str(adapter_path)
        self.lora_calls += 1

    def unload_lora(self) -> None:
        self.loaded_lora = None

    def generate(self, request: GenerationRequest, hooks=None) -> GenerationResult:
        self.requests.append(request)
        self.generate_started.set()
        self.generate_release.wait(timeout=5)
        if self.raise_oom:
            raise EngineOOM("oom")
        if self.raise_raw_oom:
            raise RuntimeError("HIP out of memory")
        if hooks is not None:
            import time
            started = time.perf_counter()
            for step in range(1, request.steps + 1):
                if hooks.cancel_check is not None and hooks.cancel_check():
                    self.cancelled_observed = True
                    break
                if hooks.on_step is not None:
                    hooks.on_step(step, request.steps,
                                  int((time.perf_counter() - started) * 1000))
                if (hooks.on_snapshot is not None and hooks.snapshot_steps
                        and step in hooks.snapshot_steps):
                    hooks.on_snapshot(step, request.steps, b"snapshot",
                                      request.width, request.height)
        return GenerationResult(data=b"png", width=request.width, height=request.height,
                                seed=request.seed or 1, inference_ms=12, tiled_vae=False)

    def unload(self) -> None:
        self.ready = False


def _settings(tmp_path: Path) -> ImageGenSettings:
    return ImageGenSettings(models_cache=tmp_path, minio_endpoint="localhost:9000",
                            minio_access_key="a", minio_secret_key="b")


def _ctx(task_id: str = "task-1", **overrides) -> TaskContext:
    spec = dict(_BASE_SPEC)
    spec.update(overrides)
    return TaskContext(task_id=task_id, component=RuntimeType.IMAGEGEN_WORKER,
                       spec=spec, timeout_seconds=120)


@pytest.mark.asyncio
async def test_assign_generates_and_reports_without_prompt_leak(tmp_path: Path) -> None:
    connector, engine, localizer = FakeConnector(), FakeEngine(), FakeLocalizer()
    handler = ImageGenTaskHandler(connector, _settings(tmp_path), engine, localizer,
                                  FakeOutputWriter())

    await handler.on_assign(_ctx())
    engine.generate_release.set()
    await handler.wait_for_idle()

    assert ("ack", ("task-1", True, None)) in connector.calls
    phases = [args[1] for kind, args in connector.calls if kind == "progress"]
    assert phases[:3] == ["loading", "loading", "running"]
    assert phases[-2:] == ["postprocessing", "postprocessing"]
    assert len(phases) > 5
    progress_values = [args[2] for kind, args in connector.calls if kind == "progress"]
    for expected in (85, 90, 95, 100):
        assert expected in progress_values
    results = [args for kind, args in connector.calls if kind == "result"]
    assert results[0][1] == "succeeded"
    assert results[0][2]["metrics"]["outputBytes"] == 3
    assert results[0][2]["output_uri"] == "s3://maas-models/images/1/task-1.png"
    assert results[0][2]["checksum"] == "sha256:test"
    assert localizer.base_calls == [("s3://maas-models/base/sdxl/", "sha256:base")]
    assert "private prompt" not in str(connector.calls)


@pytest.mark.asyncio
async def test_step_progress_and_snapshot_reported(tmp_path: Path) -> None:
    connector, engine = FakeConnector(), FakeEngine()
    handler = ImageGenTaskHandler(connector, _settings(tmp_path), engine, FakeLocalizer(),
                                  FakeOutputWriter())

    await handler.on_assign(_ctx(steps=10, snapshotEnabled=True,
                                 snapshotIntervalSteps=1))
    engine.generate_release.set()
    await handler.wait_for_idle()
    await asyncio.sleep(0.05)

    progress = [args for kind, args in connector.calls if kind == "progress"]
    assert any(args[2] > 20 for args in progress)
    assert any(args[1] == "running" and args[2] == 85 for args in progress)
    snapshots = [args for kind, args in connector.calls if kind == "snapshot"]
    assert snapshots
    assert snapshots[0][1]["key"].endswith(".png")
    assert snapshots[0][1]["step"] >= 3


def test_host_memory_guard_rejects_large_model(tmp_path: Path, monkeypatch) -> None:
    import imagegen_worker.handler as handler_module
    from imagegen_worker.settings import ImageGenSettings

    monkeypatch.setattr(handler_module, "_path_bytes", lambda _path: 30 * 1024 ** 3)
    monkeypatch.setattr(handler_module, "_read_meminfo",
                        lambda: {"MemAvailable": 8 * 1024 ** 3})
    monkeypatch.setattr(handler_module, "_read_cgroup_memory",
                        lambda: (0, 64 * 1024 ** 3, 0))
    settings = ImageGenSettings(imagegen_memory_guard_enabled=True, imagegen_host_memory_reserve_mb=4096)

    with pytest.raises(EngineHostOOM, match="系统内存不足"):
        _ensure_host_capacity(tmp_path, settings)


def test_host_memory_guard_uses_staged_budget(tmp_path: Path, monkeypatch) -> None:
    import imagegen_worker.handler as handler_module
    from imagegen_worker.settings import ImageGenSettings

    monkeypatch.setattr(handler_module, "_path_bytes", lambda _path: 30 * 1024 ** 3)
    monkeypatch.setattr(handler_module, "_read_meminfo",
                        lambda: {"MemAvailable": 13 * 1024 ** 3})
    monkeypatch.setattr(handler_module, "_read_cgroup_memory",
                        lambda: (0, 64 * 1024 ** 3, 0))
    settings = ImageGenSettings(imagegen_memory_guard_enabled=True, imagegen_host_memory_reserve_mb=4096)

    with pytest.raises(EngineHostOOM, match="系统内存不足"):
        _ensure_host_capacity(tmp_path, settings, required_bytes=19 * 1024 ** 3)


def test_host_memory_guard_allows_enough_memory(tmp_path: Path, monkeypatch) -> None:
    import imagegen_worker.handler as handler_module
    from imagegen_worker.settings import ImageGenSettings

    monkeypatch.setattr(handler_module, "_path_bytes", lambda _path: 6 * 1024 ** 3)
    monkeypatch.setattr(handler_module, "_read_meminfo",
                        lambda: {"MemAvailable": 32 * 1024 ** 3})
    monkeypatch.setattr(handler_module, "_read_cgroup_memory",
                        lambda: (0, 64 * 1024 ** 3, 0))
    settings = ImageGenSettings(imagegen_memory_guard_enabled=True, imagegen_host_memory_reserve_mb=4096)

    _ensure_host_capacity(tmp_path, settings)


def test_cgroup_guard_ignores_reclaimable_page_cache(tmp_path: Path, monkeypatch) -> None:
    import imagegen_worker.handler as handler_module
    from imagegen_worker.settings import ImageGenSettings

    # current 10 GiB 中有 6 GiB inactive_file；工作集约 4 GiB，有效余量约 28 GiB。
    monkeypatch.setattr(handler_module, "_read_meminfo",
                        lambda: {"MemAvailable": 32 * 1024 ** 3})
    monkeypatch.setattr(handler_module, "_read_cgroup_memory",
                        lambda: (10 * 1024 ** 3, 32 * 1024 ** 3, 6 * 1024 ** 3))
    settings = ImageGenSettings(imagegen_memory_guard_enabled=True,
                                imagegen_host_memory_reserve_mb=4096,
                                imagegen_cgroup_memory_reserve_mb=4096)

    _ensure_host_capacity(tmp_path, settings, required_bytes=19 * 1024 ** 3)


def test_cgroup_guard_counts_active_page_cache_as_reclaimable(tmp_path: Path, monkeypatch) -> None:
    import imagegen_worker.handler as handler_module
    from imagegen_worker.settings import ImageGenSettings

    # 32 GiB 容器中 19 GiB 是 active 文件缓存，不应被误判为工作集。
    monkeypatch.setattr(handler_module, "_read_meminfo",
                        lambda: {"MemAvailable": 30 * 1024 ** 3})
    monkeypatch.setattr(handler_module, "_read_cgroup_memory",
                        lambda: (21 * 1024 ** 3, 32 * 1024 ** 3, 20 * 1024 ** 3))
    settings = ImageGenSettings(imagegen_memory_guard_enabled=True,
                                imagegen_host_memory_reserve_mb=4096,
                                imagegen_cgroup_memory_reserve_mb=4096)

    _ensure_host_capacity(tmp_path, settings, required_bytes=20 * 1024 ** 3)


def test_cgroup_guard_rejects_when_effective_headroom_is_low(tmp_path: Path, monkeypatch) -> None:
    import imagegen_worker.handler as handler_module
    from imagegen_worker.settings import ImageGenSettings

    # 主机充足，但 cgroup 工作集 19 GiB，仅剩 13 GiB，低于 19+4 GiB。
    monkeypatch.setattr(handler_module, "_read_meminfo",
                        lambda: {"MemAvailable": 32 * 1024 ** 3})
    monkeypatch.setattr(handler_module, "_read_cgroup_memory",
                        lambda: (20 * 1024 ** 3, 32 * 1024 ** 3, 1 * 1024 ** 3))
    settings = ImageGenSettings(imagegen_memory_guard_enabled=True,
                                imagegen_host_memory_reserve_mb=4096,
                                imagegen_cgroup_memory_reserve_mb=4096)

    with pytest.raises(EngineHostOOM, match="容器内存余量不足"):
        _ensure_host_capacity(tmp_path, settings, required_bytes=19 * 1024 ** 3)


@pytest.mark.asyncio
async def test_same_base_reuses_loaded_model_and_lora(tmp_path: Path) -> None:
    connector, engine = FakeConnector(), FakeEngine()
    handler = ImageGenTaskHandler(connector, _settings(tmp_path), engine, FakeLocalizer(),
                                  FakeOutputWriter())
    ctx = _ctx("task-1", adapterUri="s3://maas-models/lora/",
               adapterDigest="sha256:lora")

    await handler.on_assign(ctx)
    engine.generate_release.set()
    await handler.wait_for_idle()
    await handler.on_assign(_ctx("task-2", adapterUri="s3://maas-models/lora/",
                                 adapterDigest="sha256:lora"))
    await handler.wait_for_idle()

    assert engine.load_calls == 1
    assert engine.lora_calls == 1
    assert engine.loaded_base == "/tmp/base"


@pytest.mark.asyncio
async def test_busy_worker_rejects_second_task(tmp_path: Path) -> None:
    connector, engine = FakeConnector(), FakeEngine()
    handler = ImageGenTaskHandler(connector, _settings(tmp_path), engine, FakeLocalizer(),
                                  FakeOutputWriter())

    await handler.on_assign(_ctx("task-1"))
    await handler.on_assign(_ctx("task-2"))
    engine.generate_release.set()
    await handler.wait_for_idle()

    assert ("ack", ("task-2", False, "worker busy")) in connector.calls


@pytest.mark.asyncio
async def test_cancel_during_generation_reports_cancelled(tmp_path: Path) -> None:
    connector, engine = FakeConnector(), FakeEngine()
    handler = ImageGenTaskHandler(connector, _settings(tmp_path), engine, FakeLocalizer(),
                                  FakeOutputWriter())

    await handler.on_assign(_ctx())
    assert await asyncio.to_thread(engine.generate_started.wait, 5)
    await handler.on_cancel("task-1", "user")
    engine.generate_release.set()
    await handler.wait_for_idle()

    results = [args for kind, args in connector.calls if kind == "result"]
    assert results[-1][1] == "cancelled"
    assert engine.cancelled_observed is True


@pytest.mark.asyncio
async def test_invalid_spec_is_rejected(tmp_path: Path) -> None:
    connector = FakeConnector()
    handler = ImageGenTaskHandler(connector, _settings(tmp_path), FakeEngine(), FakeLocalizer(),
                                  FakeOutputWriter())

    ctx = _ctx()
    ctx.spec.pop("baseDigest")
    await handler.on_assign(ctx)

    assert ("ack", ("task-1", False, "invalid imagegen spec")) in connector.calls
    errors = [args for kind, args in connector.calls if kind == "error"]
    assert errors[0][1] is ErrorCode.INVALID_PAYLOAD


@pytest.mark.asyncio
async def test_host_oom_maps_to_memory_insufficient(tmp_path: Path) -> None:
    connector, engine = FakeConnector(), FakeEngine()

    def fail_load(_path) -> None:
        raise EngineHostOOM("node memory insufficient")

    engine.load = fail_load
    handler = ImageGenTaskHandler(connector, _settings(tmp_path), engine, FakeLocalizer(),
                                  FakeOutputWriter())

    await handler.on_assign(_ctx())
    await handler.wait_for_idle()

    errors = [args for kind, args in connector.calls if kind == "error"]
    assert errors[0][1] is ErrorCode.MEMORY_INSUFFICIENT


@pytest.mark.asyncio
async def test_oom_maps_to_gpu_oom(tmp_path: Path) -> None:
    connector, engine = FakeConnector(), FakeEngine()
    engine.raise_oom = True
    handler = ImageGenTaskHandler(connector, _settings(tmp_path), engine, FakeLocalizer(),
                                  FakeOutputWriter())

    await handler.on_assign(_ctx())
    engine.generate_release.set()
    await handler.wait_for_idle()

    errors = [args for kind, args in connector.calls if kind == "error"]
    assert errors[0][1] is ErrorCode.GPU_OOM
    assert engine.ready is False
    assert handler._loaded_base_digest is None
    assert ("refresh", None) in connector.calls


@pytest.mark.asyncio
async def test_raw_hip_oom_maps_and_unloads(tmp_path: Path) -> None:
    connector, engine = FakeConnector(), FakeEngine()
    engine.raise_raw_oom = True
    handler = ImageGenTaskHandler(connector, _settings(tmp_path), engine, FakeLocalizer(),
                                  FakeOutputWriter())

    await handler.on_assign(_ctx())
    engine.generate_release.set()
    await handler.wait_for_idle()

    errors = [args for kind, args in connector.calls if kind == "error"]
    assert errors[0][1] is ErrorCode.GPU_OOM
    assert "GPU OOM" in errors[0][2]
    assert engine.ready is False


def test_node_status_reports_active_imagegen_task(tmp_path: Path) -> None:
    handler = ImageGenTaskHandler(FakeConnector(), _settings(tmp_path), FakeEngine(),
                                  FakeLocalizer(), FakeOutputWriter())
    handler._active_task = "task-1"
    tasks = handler.node_status_tasks()
    assert tasks[0].taskId == "task-1"
    assert tasks[0].runtimeType.value == "imagegen-worker"


@pytest.mark.asyncio
async def test_task_acquires_and_releases_cache_leases(tmp_path: Path) -> None:
    connector, engine = FakeConnector(), FakeEngine()
    localizer = FakeLocalizer()
    cache = FakeCache()
    localizer.cache = cache
    handler = ImageGenTaskHandler(connector, _settings(tmp_path), engine, localizer,
                                  FakeOutputWriter())

    await handler.on_assign(_ctx())
    engine.generate_release.set()
    await handler.wait_for_idle()

    assert "/tmp/base" in cache.acquired
    assert "/tmp/base" in cache.released


def test_publish_metrics_resets_idle_while_task_active(tmp_path: Path) -> None:
    metrics = FakeMetrics()
    handler = ImageGenTaskHandler(FakeConnector(), _settings(tmp_path), FakeEngine(),
                                  FakeLocalizer(), FakeOutputWriter(), metrics=metrics)
    handler._active_task = "task-active"
    handler._last_active_at -= 600
    handler.publish_metrics()
    assert metrics.idle == 0


@pytest.mark.asyncio
async def test_imagegen_residency_lease_persists_and_idle_unload_releases(
        tmp_path: Path, monkeypatch) -> None:
    import imagegen_worker.handler as handler_mod

    monkeypatch.setattr(handler_mod, "pipeline_class", lambda _path: "zimage")
    monkeypatch.setattr(handler_mod, "_gpu_mem_info", lambda: (64 * 1024 ** 3, 64 * 1024 ** 3))
    connector, engine = FakeConnector(), FakeEngine()
    lease = FakeGpuLeaseClient()
    settings = ImageGenSettings(
        models_cache=tmp_path, minio_endpoint="localhost:9000",
        minio_access_key="a", minio_secret_key="b",
        imagegen_idle_ttl_s=1, imagegen_staged_z_image=True,
        imagegen_gpu_lease_enabled=True)
    handler = ImageGenTaskHandler(connector, settings, engine, FakeLocalizer(),
                                  FakeOutputWriter(), gpu_lease_client=lease)

    await handler.on_assign(_ctx("task-1"))
    engine.generate_release.set()
    await handler.wait_for_idle()
    await handler.on_assign(_ctx("task-2"))
    await handler.wait_for_idle()
    await handler.heartbeat_gpu_lease()

    assert [item[2] for item in lease.acquired] == ["RESIDENCY"]
    assert lease.released == []
    assert lease.heartbeats == 1

    handler._last_active_at -= 2
    assert await handler.maybe_unload_idle() is True
    assert len(lease.released) == 1
    assert lease.released[0][1] == "idle_ttl"


@pytest.mark.asyncio
async def test_idle_ttl_unloads_model_and_refreshes_capabilities(tmp_path: Path) -> None:
    connector, engine = FakeConnector(), FakeEngine()
    settings = ImageGenSettings(models_cache=tmp_path, minio_endpoint="localhost:9000",
                                minio_access_key="a", minio_secret_key="b",
                                imagegen_idle_ttl_s=30)
    handler = ImageGenTaskHandler(connector, settings, engine, FakeLocalizer(),
                                  FakeOutputWriter())

    await handler.on_assign(_ctx())
    engine.generate_release.set()
    await handler.wait_for_idle()
    handler._last_active_at -= 31

    assert await handler.maybe_unload_idle() is True
    assert engine.ready is False
    assert handler._loaded_base_digest is None
    assert handler._base_local is None
    assert ("refresh", None) in connector.calls


@pytest.mark.asyncio
async def test_idle_ttl_does_not_unload_active_task(tmp_path: Path) -> None:
    connector, engine = FakeConnector(), FakeEngine()
    settings = ImageGenSettings(models_cache=tmp_path, minio_endpoint="localhost:9000",
                                minio_access_key="a", minio_secret_key="b",
                                imagegen_idle_ttl_s=1)
    handler = ImageGenTaskHandler(connector, settings, engine, FakeLocalizer(),
                                  FakeOutputWriter())

    await handler.on_assign(_ctx())
    await asyncio.sleep(0.05)
    handler._last_active_at -= 10
    assert engine.ready is True
    assert await handler.maybe_unload_idle() is False
    engine.generate_release.set()
    await handler.wait_for_idle()


@pytest.mark.asyncio
async def test_manual_unload_model(tmp_path: Path) -> None:
    connector, engine = FakeConnector(), FakeEngine()
    handler = ImageGenTaskHandler(connector, _settings(tmp_path), engine, FakeLocalizer(),
                                  FakeOutputWriter())

    await handler.on_assign(_ctx())
    engine.generate_release.set()
    await handler.wait_for_idle()

    await handler.on_config({"action": "unload_model", "reason": "manual"})
    assert engine.ready is False
    assert handler._loaded_base_digest is None


@pytest.mark.asyncio
async def test_manual_unload_refuses_busy_worker(tmp_path: Path) -> None:
    connector, engine = FakeConnector(), FakeEngine()
    handler = ImageGenTaskHandler(connector, _settings(tmp_path), engine, FakeLocalizer(),
                                  FakeOutputWriter())

    await handler.on_assign(_ctx())
    assert await handler.unload_model("manual") is False
    engine.generate_release.set()
    await handler.wait_for_idle()


def test_path_bytes_sums_model_files(tmp_path: Path) -> None:
    (tmp_path / "a.bin").write_bytes(b"x" * 10)
    sub = tmp_path / "sub"
    sub.mkdir()
    (sub / "b.bin").write_bytes(b"y" * 5)
    assert _path_bytes(tmp_path) == 15


def test_gpu_capacity_rejects_when_inference_occupies_vram(tmp_path: Path, monkeypatch) -> None:
    import imagegen_worker.handler as handler_mod

    monkeypatch.setattr(handler_mod, "_path_bytes", lambda path: 4 * 1024 ** 3)
    monkeypatch.setattr(handler_mod, "_gpu_mem_info", lambda: (2 * 1024 ** 3, 64 * 1024 ** 3))
    with pytest.raises(EngineOOM, match="可能被推理端点占用"):
        _ensure_gpu_capacity(tmp_path, "auto")


def test_gpu_capacity_skips_cpu_device(tmp_path: Path, monkeypatch) -> None:
    import imagegen_worker.handler as handler_mod

    monkeypatch.setattr(handler_mod, "_gpu_mem_info", lambda: (0, 64 * 1024 ** 3))
    _ensure_gpu_capacity(tmp_path, "cpu")


def test_capabilities_report_digest(tmp_path: Path) -> None:
    handler = ImageGenTaskHandler(FakeConnector(), _settings(tmp_path), FakeEngine(),
                                  FakeLocalizer(), FakeOutputWriter())
    handler._loaded_base_digest = "sha256:base"
    caps = handler.capabilities()
    assert caps.imageGen is not None
    assert caps.imageGen.loadedBaseDigest == "sha256:base"
    assert caps.imageGen.schedulers == ["euler"]


def test_snapshot_steps_cover_tail_and_downsample_evenly() -> None:
    dense = ImageGenTaskHandler._snapshot_steps(30, 2, 12)
    assert len(dense) == 11
    assert max(dense) == 29
    capped = ImageGenTaskHandler._snapshot_steps(30, 1, 6)
    assert len(capped) == 6
    assert min(capped) == 9
    assert max(capped) == 30
    single = ImageGenTaskHandler._snapshot_steps(30, 1, 1)
    assert single == {30}


@pytest.mark.asyncio
async def test_subject_condition_is_localized_and_passed_to_engine(tmp_path: Path) -> None:
    connector, engine, localizer = FakeConnector(), FakeEngine(), FakeLocalizer()
    handler = ImageGenTaskHandler(connector, _settings(tmp_path), engine, localizer,
                                  FakeOutputWriter())
    condition = tmp_path / "condition.png"
    Image.new("RGB", (8, 8), (255, 0, 0)).save(condition)
    localizer.condition_path = condition

    await handler.on_assign(_ctx(
        modelId="Qwen/Qwen-Image-2.1", width=512, height=512,
        conditionUri="s3://maas-app/conditions/imagegen/1/subject.png",
        conditionDigest="sha256:condition", conditionRole="subject"))
    engine.generate_release.set()
    await handler.wait_for_idle()

    assert localizer.condition_calls == [
        ("s3://maas-app/conditions/imagegen/1/subject.png", "sha256:condition")]
    assert engine.requests[0].condition_image.size == (8, 8)
    assert engine.requests[0].width == 512


def test_condition_localizer_skips_cache_metadata(tmp_path: Path) -> None:
    cache = tmp_path / "cache"
    cache.mkdir()
    (cache / "_cache-meta.json").write_text("{}", encoding="utf-8")
    image = cache / "subject.jpg"
    image.write_bytes(b"jpeg")

    class _Cache:
        def ensure(self, uri, kind, **kwargs):
            return cache

    localizer = AssetLocalizer.__new__(AssetLocalizer)
    localizer.cache = _Cache()  # type: ignore[assignment]

    assert localizer.condition("s3://b/subject.jpg", "sha256:x") == image


def test_qwen_budget_splits_standard_and_long_tasks(tmp_path: Path) -> None:
    settings = ImageGenSettings(
        models_cache=tmp_path, minio_endpoint="localhost:9000",
        minio_access_key="a", minio_secret_key="b",
        imagegen_staged_qwen_peak_mb=40960,
        imagegen_staged_qwen_long_peak_mb=45056,
        imagegen_long_prompt_tokens=1024,
        imagegen_long_resolution_pixels=512 * 512,
        imagegen_long_steps=4,
    )
    handler = ImageGenTaskHandler(FakeConnector(), settings, FakeEngine(),
                                  FakeLocalizer(), FakeOutputWriter())
    standard = SimpleNamespace(modelId="Qwen/Qwen-Image-2.1-Turbo",
                               width=512, height=512, steps=4)
    long_size = SimpleNamespace(modelId="Qwen/Qwen-Image-2.1-Turbo",
                                width=576, height=1024, steps=12)
    long_steps = SimpleNamespace(modelId="Qwen/Qwen-Image-2.1-Turbo",
                                 width=512, height=512, steps=20)
    assert handler._qwen_required_bytes("t1", standard, 100) == 40960 * 1024 ** 2
    assert handler._qwen_required_bytes("t2", standard, 1024) == 40960 * 1024 ** 2
    assert handler._qwen_required_bytes("t3", standard, 1025) == 45056 * 1024 ** 2
    assert handler._qwen_required_bytes("t4", long_size, 100) == 45056 * 1024 ** 2
    assert handler._qwen_required_bytes("t5", long_steps, 100) == 45056 * 1024 ** 2


def test_gpu_capacity_standard_budget_accepts_44gib_free(tmp_path: Path, monkeypatch) -> None:
    import imagegen_worker.handler as handler_mod

    gib = 1024 ** 3
    monkeypatch.setattr(handler_mod, "_gpu_mem_info",
                        lambda: (45 * gib, 64 * gib))
    _ensure_gpu_capacity(tmp_path, "auto", required_bytes=40 * gib,
                         headroom_bytes=4 * gib)

    monkeypatch.setattr(handler_mod, "_gpu_mem_info",
                        lambda: (43 * gib, 64 * gib))
    with pytest.raises(EngineOOM):
        _ensure_gpu_capacity(tmp_path, "auto", required_bytes=40 * gib,
                             headroom_bytes=4 * gib)

def test_worker_stats_reports_cache_and_residency(tmp_path: Path) -> None:
    """遥测快照应包含缓存计数与驻留状态。"""
    class _Telemetry:
        def __init__(self) -> None:
            self.stats = None

        def report_stats(self, stats):
            self.stats = stats
            return True

        def record_event(self, *args, **kwargs):
            return True

    telemetry = _Telemetry()
    handler = ImageGenTaskHandler(FakeConnector(), _settings(tmp_path), FakeEngine(),
                                  FakeLocalizer(), FakeOutputWriter(), telemetry=telemetry)
    handler.report_worker_stats()
    assert telemetry.stats["resident_endpoints"] == 0
    assert telemetry.stats["cache_hits"] >= 0
    assert telemetry.stats["idle_unloads"] == 0


@pytest.mark.asyncio
async def test_unload_emits_resident_timeline_event(tmp_path: Path) -> None:
    """卸载时写租约时间线事件，并带 residency leaseId。"""
    class _Telemetry:
        def __init__(self) -> None:
            self.events: list[tuple] = []

        def record_event(self, event_type, reason, detail=None, tenant_id=None,
                         lease_id=None, phase=None):
            self.events.append((event_type, reason, detail, tenant_id, lease_id, phase))
            return True

    engine = FakeEngine()
    engine.ready = True
    telemetry = _Telemetry()
    lease_client = FakeGpuLeaseClient()
    handler = ImageGenTaskHandler(FakeConnector(), _settings(tmp_path), engine,
                                  FakeLocalizer(), FakeOutputWriter(),
                                  gpu_lease_client=lease_client, telemetry=telemetry)
    handler._gpu_residency_lease = SimpleNamespace(id="lease-9", fencing_token="t")
    handler._gpu_residency_key = "sha256:base"
    handler._loaded_base_digest = "sha256:base"
    handler._loaded_at = time.time()
    handler._last_used_at = time.time()
    handler._model_id = "model-x"

    assert await handler.unload_model("manual")

    assert lease_client.released[0][0] == "lease-9"
    event = [item for item in telemetry.events if item[0] == "resident_unloaded"][0]
    assert event[1] == "manual"
    assert event[4] == "lease-9"
    assert event[5] == "resident_unloaded"
