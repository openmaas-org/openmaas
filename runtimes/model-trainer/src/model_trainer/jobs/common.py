# AI-MaaS - AI Model as a Service Platform
# Copyright (c) 2026 清如许 <solomonxu@163.com>
# SPDX-License-Identifier: Apache-2.0

"""训练作业公共数据准备：数据集下载、格式探测与 alpaca 转换。"""

from __future__ import annotations

import json
from pathlib import Path
from typing import Any

from maas_runtime.storage import MinioStorage


def download_dataset(storage: MinioStorage, bucket: str, key: str,
                     dest: Path) -> Path:
    """下载数据集：支持单文件与目录前缀（取首个 jsonl）。"""
    dest.mkdir(parents=True, exist_ok=True)
    if key.endswith("/"):
        storage.download_prefix(bucket, key, dest)
    else:
        target = dest / "raw.jsonl"
        try:
            storage.download(bucket, key, target)
            return target
        except Exception:  # noqa: BLE001 - 兼容无尾斜杠的目录前缀
            storage.download_prefix(bucket, key, dest)
    files = sorted(dest.rglob("*.jsonl"))
    if not files:
        raise FileNotFoundError(f"数据集目录中未找到 jsonl: {key}")
    return files[0]


def dataset_layout(path: Path) -> tuple[str, dict[str, str]]:
    """探测数据集格式，返回 (stage, columns)。"""
    first: dict[str, Any] = {}
    try:
        with open(path, encoding="utf-8") as handle:
            line = handle.readline().strip()
            if line:
                first = json.loads(line)
    except Exception:  # noqa: BLE001
        first = {}
    if "text" in first:
        return "pt", {"prompt": "text"}
    if "instruction" in first:
        return "sft", {"prompt": "instruction", "query": "input", "response": "output"}
    if "conversations" in first:
        return "sft", {}
    return "pt", {"prompt": "text"}


def to_alpaca(src: Path, dst: Path) -> None:
    """纯文本（{"text": ...}）转 alpaca SFT 行（instruction/output 同文本）。"""
    with open(src, encoding="utf-8") as inp, open(dst, "w", encoding="utf-8") as out:
        for line in inp:
            line = line.strip()
            if not line:
                continue
            try:
                row = json.loads(line)
            except json.JSONDecodeError:
                row = {"text": line}
            text = str(row.get("text", row.get("content", ""))).strip()
            if text:
                out.write(json.dumps({"instruction": text, "input": "", "output": text},
                                     ensure_ascii=False) + "\n")
