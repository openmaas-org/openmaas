# AI-MaaS - AI Model as a Service Platform
# Copyright (c) 2026 清如许 <solomonxu@163.com>
# SPDX-License-Identifier: Apache-2.0

from pathlib import Path

from node_agent.collector import collect_generic, detect_vendor
from node_agent.settings import NodeAgentSettings


def _prepare(tmp_path: Path) -> NodeAgentSettings:
    dev = tmp_path / "card0/device"
    (dev / "hwmon/hwmon1").mkdir(parents=True)
    (dev / "uevent").write_text("DRIVER=i915\nPCI_ID=8086:9A49\n")
    (dev / "product_name").write_text("Intel Iris Xe Graphics")
    (dev / "hwmon/hwmon1/temp1_input").write_text("52000")
    return NodeAgentSettings(vendor="", sysfs_drm_root=str(tmp_path), sysfs_root=str(tmp_path))


def test_detect_intel(tmp_path):
    assert detect_vendor(_prepare(tmp_path)) == "intel"


def test_collect_generic_model_and_temp(tmp_path):
    gpus = collect_generic(_prepare(tmp_path), "intel")
    assert len(gpus) == 1
    g = gpus[0]
    assert g["vendor"] == "intel"
    assert g["name"] == "Intel Iris Xe Graphics"
    assert g["tempC"] == 52.0
    assert g["utilPercent"] is None
