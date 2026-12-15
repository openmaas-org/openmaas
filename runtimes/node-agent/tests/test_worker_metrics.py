"""Node-agent worker metric aggregation (Phase 0)."""

from node_agent.worker_metrics import _gpu_samples, _parse


def test_parse_keeps_worker_metrics_and_labels():
    text = """
# HELP maas_worker_model_state x
maas_worker_model_state{model_digest="sha256:x",model_id="qwen",runtime_type="imagegen-worker",worker_id="w1"} 2.0
other_metric 1
"""
    samples = _parse(text)
    assert len(samples) == 1
    assert samples[0]["name"] == "maas_worker_model_state"
    assert samples[0]["labels"]["worker_id"] == "w1"
    assert samples[0]["value"] == 2.0


def test_gpu_samples_include_gtt():
    out = []
    _gpu_samples(out, {
        "gpus": [{"index": 0, "vendor": "amd", "memoryTotalBytes": 100,
                  "memoryUsedBytes": 40}],
        "gttTotalBytes": 1000,
        "gttUsedBytes": 200,
    })
    names = {item["name"] for item in out}
    assert "maas_node_gpu_memory_free_bytes" in names
    assert "maas_node_gtt_used_bytes" in names
