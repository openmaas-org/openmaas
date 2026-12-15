# AI-MaaS - AI Model as a Service Platform
# Copyright (c) 2026 清如许 <solomonxu@163.com>
# SPDX-License-Identifier: Apache-2.0

"""数据集文件分组：按 split 或顶层目录（文件组）归类，供分粒度分析。"""

from __future__ import annotations

from dataclasses import dataclass, field

# 常见 split 目录名
_SPLIT_NAMES = {"train", "training", "val", "valid", "validation", "test", "dev", "eval"}

# 扩展名 → 格式
_FORMATS = {
    "jsonl": "jsonl", "json": "json", "csv": "csv", "tsv": "tsv",
    "parquet": "parquet", "arrow": "arrow", "feather": "arrow",
    "txt": "txt", "md": "txt",
    "png": "image", "jpg": "image", "jpeg": "image", "webp": "image", "gif": "image", "bmp": "image",
    "wav": "audio", "mp3": "audio", "flac": "audio", "ogg": "audio", "m4a": "audio",
    "mp4": "video", "mkv": "video", "mov": "video", "webm": "video",
    "zip": "archive", "gz": "archive", "tar": "archive", "bz2": "archive", "xz": "archive", "zst": "archive",
}

# 结构化文本（可逐行计数/取 schema）
STRUCTURED = {"jsonl", "json", "csv", "tsv"}

# 媒体（按文件数计样本；维度/时长统计需额外依赖，暂作文件计数）
MEDIA = {"image", "audio", "video"}


def format_of(rel: str) -> str:
    """由扩展名推断格式（未知为 other）。"""
    name = rel.rsplit("/", 1)[-1]
    ext = name.rsplit(".", 1)[-1].lower() if "." in name else ""
    return _FORMATS.get(ext, "other")


def is_system_file(rel: str) -> bool:
    """系统/侧车/根级说明文件（清单、断点、隐藏、README/LICENSE）不纳入数据分组。"""
    parts = rel.split("/")
    for part in parts:
        if part.startswith("_") or part.startswith("."):
            return True
        if part.endswith("_scan") or part.endswith("_derivation"):
            return True
    if rel.lower() == "manifest.json":
        return True
    if "/" not in rel:
        stem = rel.rsplit(".", 1)[0].lower()
        if stem in ("readme", "license", "copying", "notice", "changelog"):
            return True
    return False


@dataclass
class Group:
    """一个 split/文件组。"""

    key: str
    name: str
    kind: str                 # split/file/other
    files: list[str] = field(default_factory=list)   # 相对 root 的路径


def identify_groups(root_key: str, keys: list[str]) -> list[Group]:
    """按 split/顶层目录分组（跳过系统文件）。"""
    grouped: dict[str, Group] = {}
    order: list[str] = []
    for key in keys:
        if not key.startswith(root_key):
            continue
        rel = key[len(root_key):]
        if not rel or rel.endswith("/") or is_system_file(rel):
            continue
        parts = rel.split("/")
        if len(parts) >= 3 and parts[0] == "data" and parts[1].lower() in _SPLIT_NAMES:
            name = parts[1]
            kind = "split"
        elif len(parts) >= 2:
            name = parts[0]
            kind = "split" if name.lower() in _SPLIT_NAMES else "file"
        else:
            name = "default"
            kind = "other"
        g = grouped.get(name)
        if g is None:
            g = Group(key=name, name=name, kind=kind)
            grouped[name] = g
            order.append(name)
        g.files.append(rel)
    for name in order:
        grouped[name].files.sort()
    return [grouped[name] for name in order]
