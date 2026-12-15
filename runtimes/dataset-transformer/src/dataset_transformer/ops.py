# AI-MaaS - AI Model as a Service Platform
# Copyright (c) 2026 清如许 <solomonxu@163.com>
# SPDX-License-Identifier: Apache-2.0

"""数据集派生操作：解压/规范化/转换/去重/脱敏/split（纯函数，便于测试）。"""

from __future__ import annotations

import csv
import gzip
import hashlib
import io
import json
import re
import tarfile
import zipfile
from dataclasses import dataclass, field
from pathlib import Path

TEXT_FORMATS = {"jsonl", "json", "csv", "tsv", "txt"}
STRUCTURED = {"jsonl", "json", "csv", "tsv"}
ARCHIVE_EXT = {"zip", "tar", "gz", "tgz", "bz2", "xz", "zst"}

_PII_PATTERNS = [
    (re.compile(r"[\w.+-]+@[\w-]+\.[\w.-]+"), "[EMAIL]"),
    (re.compile(r"\b1[3-9]\d{9}\b"), "[PHONE]"),
    (re.compile(r"\b\d{17}[\dXx]\b"), "[ID]"),
    (re.compile(r"\b(?:\d{1,3}\.){3}\d{1,3}\b"), "[IP]"),
]


@dataclass
class TransformStats:
    """派生处理统计。"""

    ops: list[str] = field(default_factory=list)
    input_files: int = 0
    output_files: int = 0
    input_rows: int = 0
    output_rows: int = 0
    dedup_removed: int = 0
    pii_masked: int = 0
    splits: dict[str, int] = field(default_factory=dict)
    sampled: int = 0
    leakage_rows: int = 0
    leakage_samples: list[dict] = field(default_factory=list)
    converted: list[str] = field(default_factory=list)
    skipped: list[str] = field(default_factory=list)


def sample_lines(lines: list[str], mode: str, count: int, ratio: float, seed: int) -> list[str]:
    """确定性采样（seed）：mode=count 取条数，mode=ratio 取比例。"""
    import random
    n = len(lines)
    if mode == "count":
        k = min(max(0, int(count)), n)
    else:
        k = min(n, max(0, int(round(n * float(ratio)))))
    if k >= n:
        return list(lines)
    rnd = random.Random(int(seed))
    return rnd.sample(lines, k)


def reservoir_sample(iterable, k: int, seed: int) -> list[str]:
    """蓄水池采样（流式、O(k) 内存、seed 确定性）：保留恰好 k 条。"""
    import random
    rnd = random.Random(int(seed))
    res: list[str] = []
    for n, item in enumerate(iterable, start=1):
        if len(res) < k:
            res.append(item)
        else:
            j = rnd.randint(0, n - 1)
            if j < k:
                res[j] = item
    return res


def bernoulli_ratio(iterable, ratio: float, seed: int):
    """按比例伯努利采样（流式、O(1) 内存、seed 确定性）：逐条决定是否保留。"""
    import random
    rnd = random.Random(int(seed))
    for item in iterable:
        if rnd.random() < float(ratio):
            yield item


def format_of(rel: str) -> str:
    """扩展名 → 格式。"""
    name = rel.rsplit("/", 1)[-1]
    ext = name.rsplit(".", 1)[-1].lower() if "." in name else ""
    if ext in ("jsonl", "json"):
        return "jsonl"
    if ext in ("csv", "tsv"):
        return ext
    if ext in ("txt", "md"):
        return "txt"
    if ext == "parquet":
        return "parquet"
    return ext or "other"


def is_system_file(rel: str) -> bool:
    """系统/侧车/根级说明文件排除（含任意层级的 _scan/_derivation 等）。"""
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


def is_archive(rel: str) -> bool:
    """是否压缩包。"""
    return format_of(rel) in ARCHIVE_EXT or rel.lower().endswith(".tar.gz")


def normalize_text(text: str) -> str:
    """规范化：去 BOM、\\r\\n/\\r → \\n。"""
    if text.startswith("\ufeff"):
        text = text[1:]
    return text.replace("\r\n", "\n").replace("\r", "\n")


def mask_pii(text: str) -> tuple[str, int]:
    """脱敏：邮箱/手机/身份证/IP → 占位符，返回命中数。"""
    count = 0
    for pattern, repl in _PII_PATTERNS:
        text, n = pattern.subn(repl, text)
        count += n
    return text, count


def line_hash(line: str, structured: bool) -> str:
    """行指纹：结构化按规范化 JSON，否则按原行。"""
    if structured:
        try:
            obj = json.loads(line)
            canon = json.dumps(obj, ensure_ascii=False, sort_keys=True)
        except Exception:  # noqa: BLE001
            canon = line
    else:
        canon = line
    return hashlib.sha256(canon.encode("utf-8")).hexdigest()


def apply_line_ops(lines: list[str], ops: dict, structured: bool,
                   stats: TransformStats) -> list[str]:
    """按序应用 normalize/pii/dedup（行级）。"""
    out: list[str] = []
    seen: set[str] = set()
    for line in lines:
        if "normalize" in ops:
            line = normalize_text(line)
        if "pii" in ops:
            line, n = mask_pii(line)
            stats.pii_masked += n
        if not line.strip():
            continue
        stats.input_rows += 1
        if "dedup" in ops:
            h = line_hash(line, structured)
            if h in seen:
                stats.dedup_removed += 1
                continue
            seen.add(h)
        out.append(line)
    stats.output_rows += len(out)
    return out


def split_of(index: int, ratios: dict[str, float], order: list[str]) -> str:
    """按累计比例把第 index 行路由到 split（确定性；黄金比例散列到 [0,1)）。"""
    total = sum(ratios.values()) or 1.0
    point = (index * 0.6180339887498949) % total
    acc = 0.0
    for name in order:
        acc += ratios.get(name, 0.0)
        if point < acc:
            return name
    return order[-1]


def jsonl_to_csv(lines: list[str]) -> list[str]:
    """JSONL → CSV（首行定义列；缺失补空）。"""
    rows = []
    columns: list[str] = []
    for line in lines:
        try:
            obj = json.loads(line)
        except Exception:  # noqa: BLE001
            continue
        if isinstance(obj, dict):
            if not columns:
                columns = list(obj.keys())
            rows.append(obj)
    if not columns:
        return []
    buf = io.StringIO()
    writer = csv.DictWriter(buf, fieldnames=columns, extrasaction="ignore", lineterminator="\n")
    writer.writeheader()
    for row in rows:
        writer.writerow({k: row.get(k, "") for k in columns})
    return buf.getvalue().rstrip("\n").split("\n")


def csv_to_jsonl(lines: list[str], sep: str = ",") -> list[str]:
    """CSV → JSONL。"""
    if not lines:
        return []
    reader = csv.DictReader(lines, delimiter=sep)
    return [json.dumps(dict(row), ensure_ascii=False) for row in reader]


def convert(lines: list[str], src_fmt: str, tgt_fmt: str) -> tuple[list[str], str]:
    """转换容器格式（jsonl<->csv）；不支持则原样返回。"""
    if src_fmt == tgt_fmt:
        return lines, src_fmt
    if src_fmt == "jsonl" and tgt_fmt == "csv":
        return jsonl_to_csv(lines), "csv"
    if src_fmt in ("csv", "tsv") and tgt_fmt == "jsonl":
        return csv_to_jsonl(lines, "\t" if src_fmt == "tsv" else ","), "jsonl"
    return lines, src_fmt


def decompress_archive(path: Path, dest: Path) -> list[Path]:
    """解压 zip/tar(.gz)/gz 到 dest，返回解压出的文件列表（防 Zip Slip）。"""
    dest.mkdir(parents=True, exist_ok=True)
    name = path.name.lower()
    out: list[Path] = []
    if name.endswith(".zip"):
        with zipfile.ZipFile(path) as zf:
            for member in zf.namelist():
                target = (dest / member).resolve()
                if not str(target).startswith(str(dest.resolve())):
                    raise ValueError(f"zip slip: {member}")
                if member.endswith("/"):
                    continue
                target.parent.mkdir(parents=True, exist_ok=True)
                with zf.open(member) as src, open(target, "wb") as dst:
                    dst.write(src.read())
                out.append(target)
    elif name.endswith((".tar", ".tar.gz", ".tgz", ".tar.bz2", ".tar.xz")):
        with tarfile.open(path) as tf:
            for member in tf.getmembers():
                if not member.isfile():
                    continue
                target = (dest / member.name).resolve()
                if not str(target).startswith(str(dest.resolve())):
                    raise ValueError(f"tar slip: {member.name}")
                target.parent.mkdir(parents=True, exist_ok=True)
                with tf.extractfile(member) as src, open(target, "wb") as dst:  # type: ignore[arg-type]
                    dst.write(src.read())
                out.append(target)
    elif name.endswith(".gz"):
        target = dest / path.stem
        with gzip.open(path, "rb") as src, open(target, "wb") as dst:
            dst.write(src.read())
        out.append(target)
    else:
        raise ValueError(f"unsupported archive: {path.name}")
    return out
