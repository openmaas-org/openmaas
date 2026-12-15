# AI-MaaS - AI Model as a Service Platform
# Copyright (c) 2026 清如许 <solomonxu@163.com>
# SPDX-License-Identifier: Apache-2.0

"""音频数据集加载器（ASR/Speech）：jsonl/parquet 清单 + 音频文件。

清单每行形如 ``{"audio": "a.wav", "text": "转写"}``（字段兼容 file/path 与
transcript/sentence）。返回通用样本记录（``audio_path`` 为本地绝对路径）。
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

_AUDIO_KEYS = ("audio", "file", "path", "audio_path")
_TEXT_KEYS = ("text", "transcript", "sentence", "label")


def _pick(row: dict[str, Any], keys: tuple[str, ...]) -> Any:
    for k in keys:
        if row.get(k) not in (None, ""):
            return row[k]
    return None


def to_record(row: dict[str, Any], base_dir: Path | None) -> dict[str, Any]:
    """清单行 → 样本记录：{"audio_path": 本地路径, "text": 转写}。"""
    audio = _pick(row, _AUDIO_KEYS)
    text = _pick(row, _TEXT_KEYS)
    path = None
    if audio is not None:
        p = Path(str(audio))
        path = str((base_dir / p) if (base_dir is not None and not p.is_absolute()) else p)
    return {"audio_path": path, "text": "" if text is None else str(text)}


class AudioDatasetLoader:
    """内置音频数据集加载器（name="audio"）。"""

    name = "audio"

    def _rows(self, uri: str, storage: Any, work: Path, sampling: SamplingConfig,
              max_samples: int) -> tuple[list[dict[str, Any]], Path | None]:
        rows: list[dict[str, Any]] = []
        base_dir: Path | None = None
        if uri.startswith("s3://"):
            bucket, prefix = MinioStorage.parse_uri(uri)
            dest = work / "dataset"
            names = storage.download_prefix(bucket, prefix, dest)
            logger.info("[TRAINER ASR] downloaded dataset objects=%d", len(names))
            base_dir = dest
            text_file = _pick_text_file(dest, names)
            if text_file is not None:
                _read_text_rows(text_file, rows, sampling=sampling, max_samples=max_samples)
            else:
                parquet = _pick_parquet_files(dest, names)
                if not parquet:
                    raise ValueError(f"音频数据集未找到清单文件: {names}")
                rows = _load_parquet_rows(parquet)
        else:
            base_dir = Path(uri).parent
            _read_text_rows(Path(uri), rows, sampling=sampling, max_samples=max_samples)
        return rows, base_dir

    def load(self, *, uri: str, storage: Any, work: Path, sampling: SamplingConfig,
             max_samples: int, stream_threshold: int) -> tuple[list[str], dict[str, Any]]:
        records, info = self.load_records(uri=uri, storage=storage, work=work, sampling=sampling,
                                          max_samples=max_samples, stream_threshold=stream_threshold)
        return [r["text"] for r in records], info

    def load_records(self, *, uri: str, storage: Any, work: Path, sampling: SamplingConfig,
                     max_samples: int, stream_threshold: int) -> tuple[list[dict[str, Any]], dict[str, Any]]:
        rows, base_dir = self._rows(uri, storage, work, sampling, max_samples)
        if not rows:
            raise ValueError("数据集为空，无法训练")
        sampled, info = apply_sampling(rows, sampling)
        if max_samples and len(sampled) > max_samples:
            sampled = sampled[:max_samples]
            info["sampledSamples"] = len(sampled)
            info["sampleRatio"] = (round(len(sampled) / info["totalSamples"], 6)
                                   if info["totalSamples"] else 0.0)
        info["maxSamplesCap"] = max_samples or None
        return [to_record(r, base_dir) for r in sampled], info

    def load_rows(self, *, uri: str, storage: Any, work: Path) -> list[dict[str, Any]]:
        rows, _ = self._rows(uri, storage, work, SamplingConfig(), 0)
        return rows


register(DATASET_LOADER, "audio")(AudioDatasetLoader())
