# AI-MaaS - AI Model as a Service Platform
# Copyright (c) 2026 清如许 <solomonxu@163.com>
# SPDX-License-Identifier: Apache-2.0

"""文本数据集加载器（MinIO 前缀 / 本地路径；jsonl/json/text/csv/parquet）。

大文件流式采样（不落盘）仅用于随机策略；分层需全量，走下载回退路径。
"""

from __future__ import annotations

import json
import logging
from pathlib import Path
from typing import Any

from maas_runtime.storage import MinioStorage
from model_trainer.config.registry import DATASET_LOADER, register
from model_trainer.training.sampling import SamplingConfig, apply_sampling, stream_sample

logger = logging.getLogger(__name__)

_TEXT_EXTS = (".jsonl", ".json", ".text", ".txt", ".csv", ".tsv")


def _row_to_text(row: dict[str, Any]) -> str:
    """将 JSONL 行转为训练文本（兼容 instruction/input/output 与 text）。"""
    if "text" in row and row["text"]:
        return str(row["text"])
    parts: list[str] = []
    for key in ("instruction", "input", "question", "prompt"):
        if row.get(key):
            parts.append(str(row[key]))
    for key in ("output", "answer", "expected", "response", "label"):
        if row.get(key):
            parts.append(str(row[key]))
    return "\n".join(parts) if parts else json.dumps(row, ensure_ascii=False, default=str)


def _pick_text_file(dest: Path, names: list[str]) -> Path | None:
    """从下载的数据集对象中选出文本文件；无则返回 None。"""
    def rank(name: str) -> int:
        lower = name.lower()
        for idx, ext in enumerate(_TEXT_EXTS):
            if lower.endswith(ext):
                return idx
        return -1

    candidates = [
        n for n in names
        if rank(n) >= 0
        and not Path(n).name.startswith("_")
        and Path(n).name.lower() != "readme.md"
    ]
    if not candidates:
        return None
    candidates.sort(key=lambda n: (rank(n), -(dest / n).stat().st_size if (dest / n).exists() else 0))
    return dest / candidates[0]


def _pick_parquet_files(dest: Path, names: list[str]) -> list[Path]:
    """选出 parquet 数据文件；优先 ``data/`` 目录，排除 ``metadata/``。"""
    parquet = [n for n in names if n.lower().endswith(".parquet")]
    data_parquet = [n for n in parquet if "data" in [p.lower() for p in n.split("/")[:-1]]]
    chosen = data_parquet or parquet
    return [dest / n for n in chosen]


def _load_parquet_rows(paths: list[Path]) -> list[dict[str, Any]]:
    """用 datasets(app) 读取 parquet 为行字典列表（惰性导入）。"""
    from datasets import load_dataset  # noqa: PLC0415

    dataset = load_dataset("parquet", data_files=[str(p) for p in paths], split="train")
    return [dict(row) for row in dataset]


def _read_text_rows(path: Path, rows: list[dict[str, Any]], *,
                    sampling: SamplingConfig, max_samples: int) -> None:
    """读取数据集清单到 rows。

    支持：JSON 数组（整文件，如 ``[{"audio":..,"text":..}]``）、JSONL（逐行）、纯文本（每行一样本）。
    未启用采样时可按上限提前停止。
    """
    with open(path, encoding="utf-8") as handle:
        head = handle.read(1)
        if head.lstrip() == "[":
            # 护栏：JSON 数组需整文件入内存，超大文件应改用 JSONL/分片，避免打满内存
            import os  # noqa: PLC0415

            limit_mb = int(os.environ.get("MAAS_TEXT_ARRAY_MAX_MB", "64"))
            if limit_mb > 0 and path.stat().st_size > limit_mb * 1024 * 1024:
                raise ValueError(
                    f"数据集 JSON 数组过大（>{limit_mb}MB），请改用 JSONL/parquet 或分片文件")
            handle.seek(0)
            try:
                data = json.load(handle)
            except json.JSONDecodeError:
                data = []
            for item in data:
                rows.append(item if isinstance(item, dict) else {"text": str(item)})
                if (not sampling.enabled and max_samples and len(rows) >= max_samples):
                    break
            return
        handle.seek(0)
        for line in handle:
            line = line.strip()
            if not line:
                continue
            try:
                rows.append(json.loads(line))
            except json.JSONDecodeError:
                rows.append({"text": line})
            if (not sampling.enabled and max_samples and len(rows) >= max_samples):
                break


class TextDatasetLoader:
    """内置文本数据集加载器（name="text"）。"""

    name = "text"

    def _pick_text_object(self, storage: Any, bucket: str, prefix: str) -> tuple[str, int] | None:
        """在数据集前缀中挑选文本对象（不下载）；返回 (key, size)。"""
        def rank(name: str) -> int:
            lower = name.lower()
            for idx, ext in enumerate(_TEXT_EXTS):
                if lower.endswith(ext):
                    return idx
            return -1

        best: tuple[str, int] | None = None
        best_rank = 99
        for name in storage.list_objects(bucket, prefix):
            base = name.rsplit("/", 1)[-1]
            if name.endswith("/") or base.startswith("_") or base.lower() == "readme.md":
                continue
            r = rank(name)
            if r < 0:
                continue
            try:
                size = int(storage.object_size(bucket, name))
            except Exception:  # noqa: BLE001
                continue
            if r < best_rank or (r == best_rank and (best is None or size > best[1])):
                best, best_rank = (name, size), r
        return best

    def _stream_rows(self, storage: Any, bucket: str, key: str):
        """流式按行解析文本对象（jsonl/json 逐行；否则视为纯文本行）。"""
        lower = key.lower()
        line_json = lower.endswith((".jsonl", ".json"))
        for line in storage.iter_lines(bucket, key):
            line = line.strip()
            if not line:
                continue
            if line_json:
                try:
                    yield json.loads(line)
                    continue
                except json.JSONDecodeError:
                    pass
            yield {"text": line}

    def _stream_info(self, sampling: SamplingConfig, max_samples: int,
                     total_seen: int, sampled: int, early: bool) -> dict[str, Any]:
        return {
            "enabled": sampling.enabled,
            "mode": sampling.mode,
            "strategy": sampling.strategy,
            "seed": sampling.seed,
            "totalSamples": total_seen,
            "sampledSamples": sampled,
            "sampleRatio": round(sampled / total_seen, 6) if total_seen else 0.0,
            "streamed": True,
            "earlyStopped": early,
            "maxSamplesCap": max_samples or None,
        }

    def load_rows(self, *, uri: str, storage: Any, work: Path) -> list[dict[str, Any]]:
        """按 URI 载入数据集行（文本/parquet），不做采样。"""
        rows: list[dict[str, Any]] = []
        if uri.startswith("s3://"):
            bucket, prefix = MinioStorage.parse_uri(uri)
            dest = work / ("ds-" + str(abs(hash(uri)) % 100000))
            names = storage.download_prefix(bucket, prefix, dest)
            text_file = _pick_text_file(dest, names)
            if text_file is not None:
                _read_text_rows(text_file, rows, sampling=SamplingConfig(), max_samples=0)
            else:
                parquet = _pick_parquet_files(dest, names)
                if parquet:
                    rows = _load_parquet_rows(parquet)
        else:
            _read_text_rows(Path(uri), rows, sampling=SamplingConfig(), max_samples=0)
        return rows

    def load(self, *, uri: str, storage: Any, work: Path, sampling: SamplingConfig,
             max_samples: int, stream_threshold: int) -> tuple[list[str], dict[str, Any]]:
        """加载并采样，返回 (texts, samplingInfo)。"""
        rows: list[dict[str, Any]] = []
        if uri.startswith("s3://"):
            bucket, prefix = MinioStorage.parse_uri(uri)
            cand = self._pick_text_object(storage, bucket, prefix)
            if (cand is not None and stream_threshold > 0
                    and cand[1] >= stream_threshold
                    and sampling.strategy == "random"):
                logger.info("[TRAINER LORA] streaming sample key=%s size=%s threshold=%s",
                            cand[0], cand[1], stream_threshold)
                selected, total_seen, early = stream_sample(
                    self._stream_rows(storage, bucket, cand[0]), sampling, max_samples)
                if not selected:
                    raise ValueError("数据集为空，无法训练")
                info = self._stream_info(sampling, max_samples, total_seen, len(selected), early)
                logger.info("[TRAINER LORA] sampling(stream) totalSeen=%s sampled=%s early=%s",
                            total_seen, len(selected), early)
                return [_row_to_text(r) for r in selected], info
            dest = work / "dataset"
            names = storage.download_prefix(bucket, prefix, dest)
            logger.info("[TRAINER LORA] downloaded dataset objects=%d", len(names))
            text_file = _pick_text_file(dest, names)
            if text_file is not None:
                _read_text_rows(text_file, rows, sampling=sampling, max_samples=max_samples)
            else:
                parquet = _pick_parquet_files(dest, names)
                if not parquet:
                    raise ValueError(f"数据集未找到可用文本文件: {names}")
                logger.info("[TRAINER LORA] loading parquet files=%d", len(parquet))
                rows = _load_parquet_rows(parquet)
        else:
            _read_text_rows(Path(uri), rows, sampling=sampling, max_samples=max_samples)
        if not rows:
            raise ValueError("数据集为空，无法训练")
        sampled, info = apply_sampling(rows, sampling)
        if max_samples and len(sampled) > max_samples:
            sampled = sampled[:max_samples]
            info["sampledSamples"] = len(sampled)
            info["sampleRatio"] = (round(len(sampled) / info["totalSamples"], 6)
                                   if info["totalSamples"] else 0.0)
        info["maxSamplesCap"] = max_samples or None
        if info["enabled"]:
            logger.info("[TRAINER LORA] sampling total=%s sampled=%s ratio=%s strategy=%s seed=%s",
                        info["totalSamples"], info["sampledSamples"], info["sampleRatio"],
                        info["strategy"], info["seed"])
        return [_row_to_text(r) for r in sampled], info

    def load_records(self, *, uri: str, storage: Any, work: Path, sampling: SamplingConfig,
                     max_samples: int, stream_threshold: int) -> tuple[list[dict[str, Any]], dict[str, Any]]:
        """保留原始字段的样本记录；SFT 需要 instruction/output 做 label mask。"""
        rows = self.load_rows(uri=uri, storage=storage, work=work)
        if not rows:
            raise ValueError("数据集为空，无法训练")
        sampled, info = apply_sampling(rows, sampling)
        if max_samples and len(sampled) > max_samples:
            sampled = sampled[:max_samples]
            info["sampledSamples"] = len(sampled)
            info["sampleRatio"] = (round(len(sampled) / info["totalSamples"], 6)
                                   if info["totalSamples"] else 0.0)
        info["maxSamplesCap"] = max_samples or None
        for row in sampled:
            row.setdefault("text", _row_to_text(row))
        return sampled, info


register(DATASET_LOADER, "text")(TextDatasetLoader())
