# AI-MaaS - AI Model as a Service Platform
# Copyright (c) 2026 清如许 <solomonxu@163.com>
# SPDX-License-Identifier: Apache-2.0

"""表格数据集加载器（tabular）：csv/tsv/jsonl/parquet 按行读取为列字典。

输出记录为「原始列字典」（值为字符串/数值），列类型推断、数值填充、类别编码由
训练策略在拟合阶段完成（保证编码器只在训练集上拟合）。
"""

from __future__ import annotations

import csv
import io
import json
import logging
from pathlib import Path
from typing import Any

from maas_runtime.storage import MinioStorage
from model_trainer.training.loaders.dataset_text import (
    _load_parquet_rows,
    _pick_parquet_files,
    _read_text_rows,
)
from model_trainer.config.registry import DATASET_LOADER, register
from model_trainer.training.sampling import SamplingConfig, apply_sampling

logger = logging.getLogger(__name__)

_TAB_CSV = (".csv", ".tsv")
_TAB_JSON = (".jsonl", ".json", ".ndjson")


def _pick_data_file(names: list[str]) -> str | None:
    """优先 train.*，其次首个 csv/tsv，再 jsonl/json。"""
    files = sorted(names)
    for pref in ("train", "data", "dataset"):
        for n in files:
            if Path(n).name.lower().startswith(pref) and n.lower().endswith(_TAB_CSV + _TAB_JSON):
                return n
    for n in files:
        if n.lower().endswith(_TAB_CSV):
            return n
    for n in files:
        if n.lower().endswith(_TAB_JSON):
            return n
    return None


def parse_csv_rows(path: Path) -> list[dict[str, Any]]:
    """解析 CSV/TSV（按扩展名判定分隔符）为列字典列表。"""
    sep = "\t" if path.suffix.lower() == ".tsv" else ","
    rows: list[dict[str, Any]] = []
    text = path.read_text(encoding="utf-8-sig", errors="ignore")
    reader = csv.DictReader(io.StringIO(text), delimiter=sep)
    for row in reader:
        rows.append({k: v for k, v in row.items() if k is not None})
    return rows


@register(DATASET_LOADER, "tabular")
class TabularDatasetLoader:
    """表格数据集加载器（name="tabular"）。"""

    name = "tabular"

    def _rows(self, uri: str, storage: Any, work: Path, sampling: SamplingConfig,
              max_samples: int) -> list[dict[str, Any]]:
        rows: list[dict[str, Any]] = []
        if uri.startswith("s3://"):
            bucket, prefix = MinioStorage.parse_uri(uri)
            dest = work / "dataset"
            names = storage.download_prefix(bucket, prefix, dest)
            logger.info("[TRAINER TAB] downloaded dataset objects=%d", len(names))
            picked = _pick_data_file(names)
            if picked is None:
                raise ValueError(f"表格数据集未找到数据文件(csv/tsv/jsonl/parquet): {names}")
            full = dest / picked
            if picked.lower().endswith(_TAB_CSV):
                rows = parse_csv_rows(full)
            elif picked.lower().endswith(_TAB_JSON):
                _read_text_rows(full, rows, sampling=sampling, max_samples=max_samples)
            else:
                parquet = _pick_parquet_files(dest, names)
                if not parquet:
                    raise ValueError(f"表格数据集未找到 parquet 文件: {names}")
                rows = _load_parquet_rows(parquet)
        else:
            p = Path(uri)
            if p.suffix.lower() in _TAB_CSV:
                rows = parse_csv_rows(p)
            elif p.suffix.lower() in _TAB_JSON:
                _read_text_rows(p, rows, sampling=sampling, max_samples=max_samples)
            else:
                rows = _load_parquet_rows([p])
        return rows

    def load(self, *, uri: str, storage: Any, work: Path, sampling: SamplingConfig,
             max_samples: int, stream_threshold: int) -> tuple[list[str], dict[str, Any]]:
        records, info = self.load_records(uri=uri, storage=storage, work=work, sampling=sampling,
                                          max_samples=max_samples, stream_threshold=stream_threshold)
        return [json.dumps(r, ensure_ascii=False, default=str) for r in records], info

    def load_records(self, *, uri: str, storage: Any, work: Path, sampling: SamplingConfig,
                     max_samples: int, stream_threshold: int) -> tuple[list[dict[str, Any]], dict[str, Any]]:
        rows = self._rows(uri, storage, work, sampling, max_samples)
        if not rows:
            raise ValueError("数据集为空，无法训练")
        sampled, info = apply_sampling(rows, sampling)
        if max_samples and len(sampled) > max_samples:
            sampled = sampled[:max_samples]
            info["sampledSamples"] = len(sampled)
            info["sampleRatio"] = (round(len(sampled) / info["totalSamples"], 6)
                                   if info["totalSamples"] else 0.0)
        info["maxSamplesCap"] = max_samples or None
        return sampled, info

    def load_rows(self, *, uri: str, storage: Any, work: Path) -> list[dict[str, Any]]:
        return self._rows(uri, storage, work, SamplingConfig(), 0)


register(DATASET_LOADER, "tabular")(TabularDatasetLoader())
