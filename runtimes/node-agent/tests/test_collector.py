# AI-MaaS - AI Model as a Service Platform
# Copyright (c) 2026 清如许 <solomonxu@163.com>
# SPDX-License-Identifier: Apache-2.0

from node_agent import collector
from node_agent.settings import NodeAgentSettings


def test_parse_nvidia_csv():
    out = "0, NVIDIA A100-SXM4-80GB, 535.104.05, 81920, 1024, 12, 45, 70.5, GPU-abc123"
    gpus = collector.parse_nvidia_csv(out)
    assert len(gpus) == 1
    g = gpus[0]
    assert g["vendor"] == "nvidia"
    assert g["name"] == "NVIDIA A100-SXM4-80GB"
    assert g["memoryTotalBytes"] == 81920 * 1024 * 1024
    assert g["utilPercent"] == 12
    assert g["uuid"] == "GPU-abc123"


def test_collect_env_cpu_only():
    settings = NodeAgentSettings(vendor="none", node_id="fixed-node")
    env = collector.collect_env(settings)
    assert env["gpus"] == []
    for key in ("pythonVersion", "os", "kernel", "memTotalBytes"):
        assert key in env


def test_node_identity_explicit_and_hash():
    assert collector.node_identity(NodeAgentSettings(vendor="none", node_id="n1")) == "n1"
    hashed = collector.node_identity(NodeAgentSettings(vendor="none", node_id=""))
    assert len(hashed) == 12


def test_collect_capability_cpu_only_shape():
    settings = NodeAgentSettings(vendor="none", node_id="fixed-node")
    cap = collector.collect_capability(settings)
    assert cap["schema_version"] == "1"
    assert "observed_at" in cap
    assert cap["host"]["arch"]
    assert isinstance(cap["accelerators"], list)
    assert "cpu" in cap


def test_amd_gfx_arch_from_kfd_sysfs(tmp_path):
    props = tmp_path / "class" / "kfd" / "kfd" / "topology" / "nodes" / "0"
    props.mkdir(parents=True)
    (props / "properties").write_text("gfx_target_version 110501\n", encoding="utf-8")
    settings = NodeAgentSettings(vendor="amd", sysfs_root=str(tmp_path))
    assert collector._amd_gfx_arch(settings) == "gfx1151"

    (props / "properties").write_text("gfx_target_version 90010\n", encoding="utf-8")
    assert collector._amd_gfx_arch(settings) == "gfx90a"


def test_capability_amd_unified_gtt(tmp_path):
    dev = tmp_path / "class" / "drm" / "card0" / "device"
    dev.mkdir(parents=True)
    (dev / "mem_info_gtt_total").write_text("17179869184\n", encoding="utf-8")
    (dev / "mem_info_gtt_used").write_text("18620416\n", encoding="utf-8")
    kfd = tmp_path / "class" / "kfd" / "kfd" / "topology" / "nodes" / "0"
    kfd.mkdir(parents=True)
    (kfd / "properties").write_text("gfx_target_version 110501\n", encoding="utf-8")
    settings = NodeAgentSettings(vendor="amd", sysfs_root=str(tmp_path))
    env = {"gpus": [{"vendor": "amd", "name": "Radeon 8060S", "driverVersion": "6.14",
                     "memoryTotalBytes": 68719476736, "memoryUsedBytes": 154894336,
                     "unifiedMemory": True}], "os": "Ubuntu 24.04", "kernel": "6.8",
           "cpuCores": 16, "cpuModel": "AMD Ryzen", "memTotalBytes": 67042484224,
           "memFreeBytes": 24555503616, "dockerVersion": "29.0"}
    cap = collector.collect_capability(settings, env)
    acc = cap["accelerators"][0]
    assert acc["arch"] == "gfx1151"
    assert acc["unified_memory"] is True
    assert acc["gtt_total_bytes"] == 17179869184
    assert acc["gtt_free_bytes"] == 17179869184 - 18620416
