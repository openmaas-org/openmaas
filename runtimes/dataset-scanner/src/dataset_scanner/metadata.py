# AI-MaaS - AI Model as a Service Platform
# Copyright (c) 2026 清如许 <solomonxu@163.com>
# SPDX-License-Identifier: Apache-2.0

"""数据集元数据提取：许可（README/LICENSE）。"""

from __future__ import annotations

import re

_LICENSE_FILES = ("LICENSE", "LICENSE.txt", "LICENSE.md", "COPYING", "README.md", "README")

# 许可文本 → 规范 matchType
_MATCHES = (
    (re.compile(r"apache", re.I), "apache"),
    (re.compile(r"\bmit\b", re.I), "mit"),
    (re.compile(r"\bbsd\b", re.I), "bsd"),
    (re.compile(r"cc[- ]by[- ]nc", re.I), "cc-by-nc"),
    (re.compile(r"cc[- ]by[- ]sa", re.I), "cc-by-sa"),
    (re.compile(r"cc[- ]by", re.I), "cc-by"),
    (re.compile(r"odc[- ]by", re.I), "odc-by"),
    (re.compile(r"openrail", re.I), "openrail"),
    (re.compile(r"llama", re.I), "llama-community"),
    (re.compile(r"\bgpl", re.I), "gpl"),
)


def match_type(text: str | None) -> str | None:
    """由许可文本推断规范类型。"""
    if not text:
        return None
    for pattern, value in _MATCHES:
        if pattern.search(text):
            return value
    return "custom"


def _declared_from_text(text: str) -> str | None:
    """从 README front-matter / “License:” 行提取声明的许可标识。"""
    fm = re.search(r"^\s*license\s*:\s*(.+?)\s*$", text, re.I | re.M)
    if fm:
        return fm.group(1).strip().strip('"\'')
    return None


def extract_license(storage, bucket: str, root_key: str, settings) -> dict:
    """提取数据集许可：declared/matchType/status/evidence/source。"""
    for name in _LICENSE_FILES:
        try:
            raw = storage.get_bytes(bucket, root_key + name, 0, settings.license_max_bytes)
        except Exception:  # noqa: BLE001
            continue
        text = raw.decode("utf-8", errors="ignore")
        declared = _declared_from_text(text)
        mt = match_type(declared or text[:2000])
        if declared or mt:
            return {
                "declared": declared,
                "matchType": mt,
                "status": "pass" if mt and mt != "custom" else "warn",
                "evidence": (declared or mt or "")[:500],
                "source": "license_file" if name.upper().startswith(("LICENSE", "COPYING")) else "readme",
            }
    return {"declared": None, "matchType": None, "status": "warn",
            "evidence": None, "source": "none"}
