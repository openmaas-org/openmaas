# AI-MaaS - AI Model as a Service Platform
# Copyright (c) 2026 清如许 <solomonxu@163.com>
# SPDX-License-Identifier: Apache-2.0

"""运行时能力探测（沙箱/工具版本），随 NODE_REGISTER 上报。"""

from __future__ import annotations

import json
import os
import shutil
import urllib.request
from importlib.metadata import PackageNotFoundError, version

_TOOLS = {
    "picklescan": "picklescan",
    "modelscan": "modelscan",
    "onnx": "onnx",
    "clamav": "clamscan",
}


def _pkg_version(name: str) -> str | None:
    try:
        return version(name)
    except PackageNotFoundError:
        return None
    except Exception:  # noqa: BLE001
        return None


def detect(settings) -> dict:
    """探测能力，返回 ``{"sandbox": bool, "tools": {tool: version}}``。"""
    tools: dict[str, str] = {}
    for tool, pkg in _TOOLS.items():
        if tool == "clamav":
            continue
        v = _pkg_version(pkg)
        if v:
            tools[tool] = v
    sandbox = False
    clamd_ready = settings.clamav_mode == "clamd" and os.path.exists(settings.clamav_socket)
    if getattr(settings, "clamav_enabled", False):
        if settings.clamav_mode == "clamd" and clamd_ready:
            tools["clamav"] = "clamd"
            tools["sandbox"] = "clamd"
            sandbox = True
        elif shutil.which(settings.clamav_bin):
            tools["clamav"] = "inprocess"
            tools["sandbox"] = "inprocess"
    if not sandbox:
        tools.setdefault("sandbox", "none")
    if getattr(settings, "provenance_kit_enabled", False) and settings.provenance_url:
        tools["provenance"] = _probe_provenance(settings.provenance_url)
    return {"sandbox": sandbox, "tools": tools}


def _probe_provenance(url: str) -> str:
    """探测 provenance sidecar 可用性（best-effort）。"""
    try:
        with urllib.request.urlopen(url.rstrip("/") + "/capabilities", timeout=2) as resp:
            caps = json.loads(resp.read())
        return "ok" if caps.get("cli") else "none"
    except Exception:  # noqa: BLE001
        return "unavailable"
