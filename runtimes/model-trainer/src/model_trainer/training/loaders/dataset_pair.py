# AI-MaaS - AI Model as a Service Platform
# Copyright (c) 2026 清如许 <solomonxu@163.com>
# SPDX-License-Identifier: Apache-2.0

"""句对/三元组数据集加载器（嵌入/重排）：jsonl/parquet 清单。

兼容形态：
- 三元组：``{"query","positive","negative"}``（别名 source/pos/neg 等）；
- 句对+标签（重排）：``{"text_a","text_b","label"}``（别名 sentence1/2、premise/hypothesis）。
"""

from __future__ import annotations

import logging
from pathlib import Path
from typing import Any

from maas_runtime.storage import MinioStorage
from model_trainer.training.loaders.dataset_text import (
    _load_parquet_rows,
    _pick_parquet_files,
    _pick_text_file,
    _read_text_rows,
)
from model_trainer.config.registry import DATASET_LOADER, register
from model_trainer.training.sampling import SamplingConfig, apply_sampling

logger = logging.getLogger(__name__)

_QUERY = ("query", "question", "source", "anchor", "text", "prompt")
_POS = ("positive", "pos", "response", "answer", "target", "text_a")
_NEG = ("negative", "neg", "rejected")
_A = ("text_a", "sentence1", "premise", "query", "text")
_B = ("text_b", "sentence2", "hypothesis", "positive", "response")
_LABEL = ("label", "score", "similarity")


def _first(row: dict[str, Any], keys: tuple[str, ...]) -> Any:
    for k in keys:
        if row.get(k) not in (None, ""):
            return row[k]
    return None


def to_record(row: dict[str, Any]) -> dict[str, Any]:
    """清单行 → 归一化记录（三元组或带标签句对）。"""
    neg = _first(row, _NEG)
    if neg is not None:
        return {"query": str(_first(row, _QUERY) or ""), "positive": str(_first(row, _POS) or ""),
                "negative": str(neg)}
    label = _first(row, _LABEL)
    if label is not None or row.get("text_b") not in (None, "") or row.get("sentence2") not in (None, ""):
        return {"text_a": str(_first(row, _A) or ""), "text_b": str(_first(row, _B) or ""),
                "label": float(label) if label is not None else 0.0}
    # 退化：仅 query/positive 对（对比学习）
    return {"query": str(_first(row, _QUERY) or ""), "positive": str(_first(row, _POS) or "")}


@register(DATASET_LOADER, "pair")
class PairDatasetLoader:
    """句对/三元组加载器（name="pair"）。"""

    name = "pair"

    def _rows(self, uri: str, storage: Any, work: Path, sampling: SamplingConfig,
              max_samples: int) -> list[dict[str, Any]]:
        rows: list[dict[str, Any]] = []
        if uri.startswith("s3://"):
            bucket, prefix = MinioStorage.parse_uri(uri)
            dest = work / "dataset"
            names = storage.download_prefix(bucket, prefix, dest)
            logger.info("[TRAINER EMB] downloaded dataset objects=%d", len(names))
            text_file = _pick_text_file(dest, names)
            if text_file is not None:
                _read_text_rows(text_file, rows, sampling=sampling, max_samples=max_samples)
            else:
                parquet = _pick_parquet_files(dest, names)
                if not parquet:
                    raise ValueError(f"句对数据集未找到清单文件: {names}")
                rows = _load_parquet_rows(parquet)
        else:
            _read_text_rows(Path(uri), rows, sampling=sampling, max_samples=max_samples)
        return rows

    def load(self, *, uri: str, storage: Any, work: Path, sampling: SamplingConfig,
             max_samples: int, stream_threshold: int) -> tuple[list[str], dict[str, Any]]:
        records, info = self.load_records(uri=uri, storage=storage, work=work, sampling=sampling,
                                          max_samples=max_samples, stream_threshold=stream_threshold)
        return [str(r.get("query") or r.get("text_a") or "") for r in records], info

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
        return [to_record(r) for r in sampled], info

    def load_rows(self, *, uri: str, storage: Any, work: Path) -> list[dict[str, Any]]:
        return self._rows(uri, storage, work, SamplingConfig(), 0)


register(DATASET_LOADER, "pair")(PairDatasetLoader())
