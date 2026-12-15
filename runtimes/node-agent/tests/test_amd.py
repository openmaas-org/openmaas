# AI-MaaS - AI Model as a Service Platform
# Copyright (c) 2026 清如许 <solomonxu@163.com>
# SPDX-License-Identifier: Apache-2.0

from pathlib import Path

from node_agent.collector import collect_amd
from node_agent.settings import NodeAgentSettings


def test_collect_amd_dynamic_hwmon(tmp_path: Path):
    dev = tmp_path / "card0/device"
    (dev / "hwmon/hwmon4").mkdir(parents=True)
    (dev / "mem_info_vram_total").write_text("68719476736")
    (dev / "mem_info_vram_used").write_text("8000000000")
    (dev / "gpu_busy_percent").write_text("37")
    (dev / "hwmon/hwmon4/temp1_input").write_text("45000")       # 45C
    (dev / "hwmon/hwmon4/power1_average").write_text("30000000")  # 30W
    settings = NodeAgentSettings(vendor="amd", gpu_name="Radeon 8060S",
                                 sysfs_drm_root=str(tmp_path), sysfs_root=str(tmp_path))
    gpus = collect_amd(settings)
    assert len(gpus) == 1
    g = gpus[0]
    assert g["vendor"] == "amd"
    assert g["name"] == "Radeon 8060S"
    assert g["memoryTotalBytes"] == 68719476736
    assert g["utilPercent"] == 37
    assert g["tempC"] == 45.0
    assert g["powerW"] == 30.0
