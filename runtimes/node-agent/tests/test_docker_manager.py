# AI-MaaS - AI Model as a Service Platform
# Copyright (c) 2026 清如许 <solomonxu@163.com>
# SPDX-License-Identifier: Apache-2.0

from node_agent.docker_manager import build_run_kwargs
from node_agent.settings import NodeAgentSettings


def _spec():
    return {
        "componentId": "9001", "role": "model-server", "name": "infer-worker-1",
        "image": "maas/model-server", "tag": "0.1.0",
        "ports": [{"name": "http", "containerPort": 8000, "protocol": "tcp"}],
        "resources": {"cpu": 4, "memory": 16384, "gpuCount": 1},
        "env": {"MAAS_HUB_URL": "ws://gw:8080/ws/serving"},
        "restartPolicy": "unless-stopped", "logLevel": "INFO",
    }


def test_build_run_kwargs_nvidia():
    kwargs = build_run_kwargs(_spec(), NodeAgentSettings(), vendor="nvidia")
    assert kwargs["image"] == "maas/model-server:0.1.0"
    assert kwargs["name"] == "maas-infer-worker-1"
    assert kwargs["labels"]["maas.component_id"] == "9001"
    assert kwargs["ports"] == {"8000/tcp": None}
    assert kwargs["device_requests"][0]["Count"] == 1
    assert kwargs["mem_limit"] == 16384 * 1024 * 1024


def test_build_run_kwargs_injects_tz_and_respects_override():
    # 默认注入 TZ/MAAS_TZ（Asia/Shanghai）
    kwargs = build_run_kwargs(_spec(), NodeAgentSettings(), vendor="cpu")
    assert kwargs["environment"]["TZ"] == "Asia/Shanghai"
    assert kwargs["environment"]["MAAS_TZ"] == "Asia/Shanghai"
    # 组件规格 env.TZ 优先
    spec = _spec()
    spec["env"] = {"TZ": "America/New_York"}
    kwargs2 = build_run_kwargs(spec, NodeAgentSettings(), vendor="cpu")
    assert kwargs2["environment"]["TZ"] == "America/New_York"
    assert kwargs2["environment"]["MAAS_TZ"] == "America/New_York"


def test_build_run_kwargs_passes_command():
    spec = _spec()
    spec["command"] = ["--model", "/models/x", "--port", "8000"]
    kwargs = build_run_kwargs(spec, NodeAgentSettings(), vendor="cpu")
    assert kwargs["entrypoint"] == ["--model", "/models/x", "--port", "8000"]
    assert kwargs["healthcheck"] == {"test": ["NONE"]}


def test_build_run_kwargs_amd_devices():
    kwargs = build_run_kwargs(_spec(), NodeAgentSettings(), vendor="amd")
    assert "/dev/kfd:/dev/kfd" in kwargs["devices"]
    assert "44" in kwargs["group_add"] and "993" in kwargs["group_add"]
    assert "device_requests" not in kwargs


def test_build_run_kwargs_defaults_tag_and_rejects_missing_image():
    spec = _spec()
    spec.pop("tag")
    kwargs = build_run_kwargs(spec, NodeAgentSettings(), vendor="cpu")
    assert kwargs["image"] == "maas/model-server"   # 无 tag 时按原样引用

    bad = _spec()
    bad["image"] = None
    import pytest
    with pytest.raises(ValueError):
        build_run_kwargs(bad, NodeAgentSettings(), vendor="cpu")


class _FakeContainer:
    """最小容器替身：仅提供 diagnose 所需接口。"""

    def __init__(self, attrs, logs=b""):
        self.attrs = attrs
        self._logs = logs

    def reload(self):
        return None

    def logs(self, tail=200, timestamps=False):
        return self._logs


def _manager_with(container):
    from node_agent.docker_manager import DockerManager
    mgr = DockerManager(NodeAgentSettings())
    mgr._find = lambda component_id: container  # noqa: SLF001 - 测试替身
    return mgr


def test_diagnose_reports_exited_container():
    attrs = {
        "State": {"Status": "exited", "Running": False, "ExitCode": 1, "OOMKilled": True,
                  "Error": "boom", "StartedAt": "t0", "FinishedAt": "t1"},
        "Config": {"Image": "maas/image-builder:0.2.5", "Entrypoint": ["/boot"], "Cmd": ["--x"]},
        "HostConfig": {"Privileged": False, "Binds": ["/run/maas-buildkit:/run/buildkit"]},
        "RestartCount": 3,
        "Image": "sha256:abc",
    }
    info = _manager_with(_FakeContainer(attrs, b"line-1\nline-2\n")).diagnose("9001", tail=5)
    assert info["exists"] is True
    assert info["status"] == "exited"
    assert info["exitCode"] == 1
    assert info["oomKilled"] is True
    assert info["error"] == "boom"
    assert info["restartCount"] == 3
    assert info["binds"] == ["/run/maas-buildkit:/run/buildkit"]
    assert info["logs"] == ["line-1", "line-2"]


def test_diagnose_missing_container():
    info = _manager_with(None).diagnose("9001", tail=5)
    assert info["exists"] is False
    assert info["status"] == "missing"
    assert info["logs"] == []


def test_diagnose_skips_logs_when_tail_zero():
    attrs = {"State": {"Status": "running", "Running": True},
             "Config": {}, "HostConfig": {}}
    info = _manager_with(_FakeContainer(attrs, b"noise\n")).diagnose("9001", tail=0)
    assert info["logs"] == []


def test_run_kwargs_jetson_uses_runtime_not_device_requests(monkeypatch):
    """Jetson（aarch64/nvidia）：不用 device_requests，改用 nvidia runtime。"""
    import platform
    monkeypatch.setattr(platform, "machine", lambda: "aarch64")
    kwargs = build_run_kwargs(_spec(), NodeAgentSettings(), vendor="nvidia")
    assert "device_requests" not in kwargs
    assert kwargs.get("runtime") == "nvidia"


def test_run_kwargs_amd64_nvidia_uses_device_requests(monkeypatch):
    import platform
    monkeypatch.setattr(platform, "machine", lambda: "x86_64")
    kwargs = build_run_kwargs(_spec(), NodeAgentSettings(), vendor="nvidia")
    assert kwargs["device_requests"][0]["Count"] == 1
    assert "runtime" not in kwargs


def test_job_run_kwargs_applies_resource_governance():
    settings = NodeAgentSettings(
        job_cgroup_parent="maas-batch.slice",
        job_cpuset_cpus="8-31",
        job_cpu_shares=256,
        job_pids_limit=2048,
        job_shm_size_bytes=2 * 1024 * 1024 * 1024,
        job_oom_score_adj=500,
        job_no_swap=True,
    )
    kwargs = build_run_kwargs(_spec(), settings, vendor="amd", job=True)
    assert kwargs["mem_limit"] == 16384 * 1024 * 1024
    assert kwargs["memswap_limit"] == kwargs["mem_limit"]
    assert kwargs["cpu_shares"] == 256
    assert kwargs["cpuset_cpus"] == "8-31"
    assert kwargs["pids_limit"] == 2048
    assert kwargs["shm_size"] == 2 * 1024 * 1024 * 1024
    assert kwargs["oom_score_adj"] == 500
    assert kwargs["init"] is True
    assert kwargs["cgroup_parent"] == "maas-batch.slice"
    assert kwargs["log_config"]["Config"]["max-size"] == "50m"


def test_component_run_kwargs_does_not_apply_job_limits():
    settings = NodeAgentSettings(
        job_cgroup_parent="maas-batch.slice",
        job_cpuset_cpus="8-31",
        job_no_swap=True,
    )
    kwargs = build_run_kwargs(_spec(), settings, vendor="cpu")
    assert "memswap_limit" not in kwargs
    assert "cpuset_cpus" not in kwargs
    assert "pids_limit" not in kwargs
    assert "cgroup_parent" not in kwargs


def test_component_cgroup_parent_can_be_declared_in_spec():
    spec = _spec()
    spec["cgroupParent"] = "maas-build.slice"
    kwargs = build_run_kwargs(spec, NodeAgentSettings(), vendor="cpu")
    assert kwargs["cgroup_parent"] == "maas-build.slice"


def test_build_components_use_build_cgroup_parent():
    settings = NodeAgentSettings(build_cgroup_parent="maas-build.slice")
    spec = _spec()
    spec["role"] = "buildkit"
    kwargs = build_run_kwargs(spec, settings, vendor="cpu")
    assert kwargs["cgroup_parent"] == "maas-build.slice"
