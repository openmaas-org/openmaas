# AI-MaaS - AI Model as a Service Platform
# Copyright (c) 2026 清如许 <solomonxu@163.com>
# SPDX-License-Identifier: Apache-2.0

"""偏好数据集加载器（DPO/ORPO 等）：jsonl/parquet 清单。

兼容形态（每行一条偏好样本）：
- 三段：``{"prompt","chosen","rejected"}``（别名 instruction/query/input、response/answer、neg 等）；
- 会话：``{"messages":[{"role","content"}...]}``（取最后一条 assistant 为 chosen，需配合 rejected）。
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

_PROMPT = ("prompt", "instruction", "query", "question", "input", "source")
_CHOSEN = ("chosen", "response", "answer", "positive", "preferred", "target")
_REJECTED = ("rejected", "negative", "neg", "dispreferred", "worse")


def _first(row: dict[str, Any], keys: tuple[str, ...]) -> Any:
    for k in keys:
        if row.get(k) not in (None, ""):
            return row[k]
    return None


def _from_messages(row: dict[str, Any]) -> dict[str, Any]:
    """从 messages 会话抽取 prompt(用户) 与 chosen(助手)。"""
    msgs = row.get("messages")
    if not isinstance(msgs, list) or not msgs:
        return {}
    users = [str(m.get("content", "")) for m in msgs if isinstance(m, dict) and m.get("role") == "user"]
    assists = [str(m.get("content", "")) for m in msgs if isinstance(m, dict) and m.get("role") == "assistant"]
    return {"prompt": users[-1] if users else "", "chosen": assists[-1] if assists else ""}


def to_record(row: dict[str, Any]) -> dict[str, Any] | None:
    """清单行 → 归一化偏好记录；缺少必要字段返回 None（调用方过滤）。"""
    prompt = _first(row, _PROMPT)
    chosen = _first(row, _CHOSEN)
    rejected = _first(row, _REJECTED)
    if chosen is None or rejected is None:
        msg = _from_messages(row)
        prompt = prompt if prompt is not None else msg.get("prompt")
        chosen = chosen if chosen is not None else msg.get("chosen")
    if chosen is None or rejected is None:
        return None
    return {"prompt": str(prompt or ""), "chosen": str(chosen), "rejected": str(rejected)}


@register(DATASET_LOADER, "preference")
class PreferenceDatasetLoader:
    """偏好数据集加载器（name="preference"）。"""

    name = "preference"

    def _rows(self, uri: str, storage: Any, work: Path, sampling: SamplingConfig,
              max_samples: int) -> list[dict[str, Any]]:
        rows: list[dict[str, Any]] = []
        if uri.startswith("s3://"):
            bucket, prefix = MinioStorage.parse_uri(uri)
            dest = work / "dataset"
            names = storage.download_prefix(bucket, prefix, dest)
            logger.info("[TRAINER DPO] downloaded dataset objects=%d", len(names))
            text_file = _pick_text_file(dest, names)
            if text_file is not None:
                _read_text_rows(text_file, rows, sampling=sampling, max_samples=max_samples)
            else:
                parquet = _pick_parquet_files(dest, names)
                if not parquet:
                    raise ValueError(f"偏好数据集未找到清单文件: {names}")
                rows = _load_parquet_rows(parquet)
        else:
            _read_text_rows(Path(uri), rows, sampling=sampling, max_samples=max_samples)
        return rows

    def load(self, *, uri: str, storage: Any, work: Path, sampling: SamplingConfig,
             max_samples: int, stream_threshold: int) -> tuple[list[str], dict[str, Any]]:
        records, info = self.load_records(uri=uri, storage=storage, work=work, sampling=sampling,
                                          max_samples=max_samples, stream_threshold=stream_threshold)
        return [str(r.get("prompt") or "") for r in records], info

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
        records = [r for r in (to_record(row) for row in sampled) if r is not None]
        if not records:
            raise ValueError("偏好数据集无有效样本（需 prompt/chosen/rejected）")
        return records, info

    def load_rows(self, *, uri: str, storage: Any, work: Path) -> list[dict[str, Any]]:
        return self._rows(uri, storage, work, SamplingConfig(), 0)


register(DATASET_LOADER, "preference")(PreferenceDatasetLoader())
