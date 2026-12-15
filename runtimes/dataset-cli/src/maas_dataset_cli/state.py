# AI-MaaS - AI Model as a Service Platform
# Copyright (c) 2026 清如许 <solomonxu@163.com>
# SPDX-License-Identifier: Apache-2.0

"""上传断点续传状态：持久化到 ``~/.maas/uploads/<hash>.json``。"""

from __future__ import annotations

import hashlib
import json
from pathlib import Path
from typing import Any


def _state_dir() -> Path:
    path = Path.home() / ".maas" / "uploads"
    path.mkdir(parents=True, exist_ok=True)
    return path


def state_key(dataset_id: str, rel_path: str, size: int, mtime_ns: int) -> str:
    """状态键：数据集 + 相对路径 + 大小 + mtime 的哈希。"""
    raw = f"{dataset_id}|{rel_path}|{size}|{mtime_ns}".encode("utf-8")
    return hashlib.sha1(raw).hexdigest()


def load(dataset_id: str, rel_path: str, size: int, mtime_ns: int) -> dict | None:
    """读取续传状态，无则 None。"""
    file = _state_dir() / f"{state_key(dataset_id, rel_path, size, mtime_ns)}.json"
    if not file.is_file():
        return None
    try:
        return json.loads(file.read_text(encoding="utf-8"))
    except Exception:  # noqa: BLE001
        return None


def save(dataset_id: str, rel_path: str, size: int, mtime_ns: int, state: dict) -> None:
    """写入续传状态。"""
    file = _state_dir() / f"{state_key(dataset_id, rel_path, size, mtime_ns)}.json"
    file.write_text(json.dumps(state), encoding="utf-8")


def clear(dataset_id: str, rel_path: str, size: int, mtime_ns: int) -> None:
    """清除续传状态（上传完成）。"""
    file = _state_dir() / f"{state_key(dataset_id, rel_path, size, mtime_ns)}.json"
    file.unlink(missing_ok=True)


def entries_for(listing: list[tuple[str, int]]) -> list[dict[str, Any]]:
    """构造 finalize 条目（path/size）。"""
    return [{"path": rel, "size": size} for rel, size in listing]
