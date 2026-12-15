# AI-MaaS - AI Model as a Service Platform
# Copyright (c) 2026 清如许 <solomonxu@163.com>
# SPDX-License-Identifier: Apache-2.0

from node_agent import collector
from node_agent.settings import NodeAgentSettings


def test_collect_ascend_vendor_and_env():
    settings = NodeAgentSettings(vendor="huawei", gpu_name="Ascend 910B")
    gpus = collector.collect_ascend(settings)
    assert gpus
    assert gpus[0]["vendor"] == "huawei"
    assert gpus[0]["name"] == "Ascend 910B"

    env = collector.collect_env(settings)
    assert any(g["vendor"] == "huawei" for g in env["gpus"])
    assert "cannVersion" in env


def test_detect_vendor_huawei_via_npu_smi(monkeypatch):
    monkeypatch.setattr(collector.shutil, "which", lambda name: "/usr/bin/npu-smi" if name == "npu-smi" else None)
    monkeypatch.setattr(collector, "_davinci_devices", lambda: [])
    settings = NodeAgentSettings(vendor="", node_id="n1")
    assert collector.detect_vendor(settings) == "huawei"
