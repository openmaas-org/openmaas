# AI-MaaS - AI Model as a Service Platform
# Copyright (c) 2026 清如许 <solomonxu@163.com>
# SPDX-License-Identifier: Apache-2.0

from node_agent.gpu_reporter import build_gpu_register, build_gpu_report


def _env():
    return {
        "gpus": [{"index": 0, "vendor": "amd", "name": "Radeon 8060S",
                  "memoryTotalBytes": 1000, "memoryUsedBytes": 400,
                  "utilPercent": 12.7, "tempC": 48.4, "powerW": 35.9, "rocmVersion": "7.2"}],
        "rocmVersion": "7.2", "_hostname": "gpu-01", "_ipAddress": None,
    }


def test_build_gpu_register():
    payload = build_gpu_register(_env())
    assert payload["gpus"][0]["deviceIndex"] == 0
    assert payload["gpus"][0]["vramTotalBytes"] == 1000
    assert payload["rocmVersion"] == "7.2"


def test_build_gpu_report():
    payload = build_gpu_report(_env())
    g = payload["gpus"][0]
    assert g["vramUsedBytes"] == 400
    assert g["vramFreeBytes"] == 600
    assert g["utilPercent"] == 12
    assert g["state"] == "active"


def _bare_handler(max_pending=2):
    """绕过采集的处理器（仅测缓冲/确认逻辑）。"""
    from node_agent.gpu_reporter import GpuReporterHandler
    h = GpuReporterHandler.__new__(GpuReporterHandler)
    h._pending = {}
    h._pending_order = []
    h._max_pending = max_pending
    h._seq = 0
    h._docker = None
    return h


def test_pending_buffer_and_ack():
    import asyncio
    h = _bare_handler()
    h._remember(1, {"seq": 1})
    h._remember(2, {"seq": 2})
    assert list(h._pending) == [1, 2]
    asyncio.run(h.on_gpu_report_ack(1))
    assert list(h._pending) == [2]
    # 超出上限淘汰最旧
    h._remember(3, {"seq": 3})
    h._remember(4, {"seq": 4})
    assert 2 not in h._pending and 3 in h._pending and 4 in h._pending


def test_gpu_kill_refuses_system_pid():
    import asyncio

    class _Conn:
        def __init__(self):
            self.sent = []

        async def send(self, mtype, payload=None):
            self.sent.append((mtype, payload))

    h = _bare_handler()
    c = _Conn()
    asyncio.run(h.on_gpu_kill({"commandId": "c1", "deviceIndex": 0, "pids": [1], "signal": "TERM"}, c))
    assert c.sent and c.sent[0][1]["ok"] is False


def test_merge_container_pids_and_device_index():
    from node_agent.gpu_reporter import _device_index, merge_container_pids

    reports = [{"deviceIndex": 0, "containers": []}, {"deviceIndex": 1}]
    merge_container_pids(reports, [("comp", 1, [42, 43]), ("c0", 0, [])])
    assert reports[1]["containers"][0]["pids"] == [42, 43]
    assert reports[0]["containers"] == []
    assert _device_index(["HIP_VISIBLE_DEVICES=1"], []) == 1
    assert _device_index([], ["/dev/dri/renderD130"]) == 1
