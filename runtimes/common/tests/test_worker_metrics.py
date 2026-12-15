"""Worker residency metrics (Phase 0)."""

from prometheus_client import generate_latest

from maas_runtime.worker_metrics import WorkerMetrics


def test_worker_metrics_exposes_state_and_inflight():
    metrics = WorkerMetrics("worker-test", "imagegen-worker")
    metrics.set_state("LOADED", "qwen-image", "sha256:abc", "qwen-image")
    metrics.set_inflight(1)
    metrics.set_idle(12.5, "qwen-image")
    metrics.set_memory(100, 200)

    text = generate_latest().decode()
    assert 'maas_worker_model_state{model_digest="sha256:abc"' in text
    assert 'maas_worker_inflight_requests{runtime_type="imagegen-worker",worker_id="worker-test"' in text
    assert "maas_worker_idle_seconds" in text
    assert "maas_worker_gpu_allocated_bytes" in text


def test_worker_metrics_state_info_has_single_active_state():
    metrics = WorkerMetrics("worker-state-test", "model-inference-worker")
    metrics.set_state("LOADED", "m", "d")
    metrics.set_state("COLD")

    text = generate_latest().decode()
    assert 'state="LOADED"' in text
    assert 'state="COLD"' in text
