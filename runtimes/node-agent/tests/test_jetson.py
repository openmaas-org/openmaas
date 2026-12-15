# AI-MaaS - AI Model as a Service Platform
# Copyright (c) 2026 清如许 <solomonxu@163.com>
# SPDX-License-Identifier: Apache-2.0

from pathlib import Path

from node_agent.collector import collect_jetson, is_tegra
from node_agent.settings import NodeAgentSettings


def _prepare(tmp_path: Path) -> NodeAgentSettings:
    (tmp_path / "devices/gpu.0").mkdir(parents=True)
    (tmp_path / "devices/gpu.0/load").write_text("350")          # 0-1000 -> 35%
    (tmp_path / "class/thermal/thermal_zone0").mkdir(parents=True)
    (tmp_path / "class/thermal/thermal_zone0/type").write_text("gpu")
    (tmp_path / "class/thermal/thermal_zone0/temp").write_text("45000")
    (tmp_path / "model").write_text("NVIDIA Jetson AGX Orin Developer Kit")
    return NodeAgentSettings(jetson=True, sysfs_root=str(tmp_path),
                             device_tree_root=str(tmp_path),
                             mem_total_bytes=32 * 1024**3, mem_free_bytes=20 * 1024**3)


def test_is_tegra_via_gpu_load(tmp_path):
    settings = _prepare(tmp_path)
    assert is_tegra(settings)


def test_collect_jetson_unified_memory(tmp_path):
    gpu = collect_jetson(_prepare(tmp_path))
    assert gpu["vendor"] == "nvidia"
    assert gpu["unifiedMemory"] is True
    assert gpu["name"] == "NVIDIA Jetson AGX Orin Developer Kit"
    assert gpu["utilPercent"] == 35.0
    assert gpu["tempC"] == 45.0
    assert gpu["powerW"] is None
    assert gpu["memoryTotalBytes"] == 32 * 1024**3
    assert gpu["memoryUsedBytes"] == 12 * 1024**3
