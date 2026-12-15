# AI-MaaS - AI Model as a Service Platform
# Copyright (c) 2026 清如许 <solomonxu@163.com>
# SPDX-License-Identifier: Apache-2.0

"""多模态（图像-文本 / 交错对话）数据集加载器：jsonl/parquet 清单 + 图像文件。

清单每行形如 ``{"image":"a.jpg","conversations":[{"from":"human","value":"..."},
{"from":"gpt","value":"..."}]}``，或简式 ``{"image":"a.jpg","text":"描述"}``。
"""

from __future__ import annotations

import json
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

_IMAGE_KEYS = ("image", "img", "image_path", "image_uri",
               "file_name", "filename", "image_file", "img_name")
_TEXT_KEYS = ("text", "caption", "value", "answers", "answer", "response", "label")
_PROMPT_KEYS = ("question", "prompt", "instruction")
_CONV_KEYS = ("conversations", "messages")
_IMAGE_EXTS = (".jpg", ".jpeg", ".png", ".webp", ".bmp", ".gif")


def _resolve_image(base_dir: Path | None, name: Any) -> str:
    """解析图像路径：绝对/相对存在直用；否则在 base_dir 下按 basename 搜索。"""
    p = Path(str(name))
    if p.is_absolute() and p.exists():
        return str(p)
    if base_dir is not None:
        cand = base_dir / p
        if cand.exists():
            return str(cand)
        for found in base_dir.rglob(p.name):
            if found.is_file():
                return str(found)
        return str(cand)
    return str(p)


def _extract_archives(dest: Path) -> None:
    """解压下载前缀内的 zip 归档到同名目录（便于发现清单/图像）。"""
    import zipfile  # noqa: PLC0415

    for z in list(dest.rglob("*.zip")):
        target = z.with_suffix("")
        try:
            target.mkdir(parents=True, exist_ok=True)
            with zipfile.ZipFile(z) as archive:
                archive.extractall(target)
            logger.info("[TRAINER VLM] extracted archive %s", z.name)
        except Exception as ex:  # noqa: BLE001 - 解压失败不阻断
            logger.warning("[TRAINER VLM] extract failed %s: %s", z.name, ex)


def _first(row: dict[str, Any], keys: tuple[str, ...]) -> Any:
    for k in keys:
        if row.get(k) not in (None, ""):
            return row[k]
    return None


def to_record(row: dict[str, Any], base_dir: Path | None) -> dict[str, Any]:
    """清单行 → 样本记录：{"image_path": 本地路径, "messages"|"text": ...}。"""
    image = _first(row, _IMAGE_KEYS)
    path = _resolve_image(base_dir, image) if image is not None else None
    conv = _first(row, _CONV_KEYS)
    if isinstance(conv, str):
        try:
            conv = json.loads(conv)
        except json.JSONDecodeError:
            conv = None
    record: dict[str, Any] = {"image_path": path}
    if isinstance(conv, list) and conv:
        record["messages"] = conv
        return record
    prompt = _first(row, _PROMPT_KEYS)
    answer = _first(row, _TEXT_KEYS)
    parts = [str(x) for x in (prompt, answer) if x not in (None, "")]
    record["text"] = "\n".join(parts)
    return record


class MultimodalDatasetLoader:
    """内置多模态数据集加载器（name="multimodal"）。"""

    name = "multimodal"

    def _rows(self, uri: str, storage: Any, work: Path, sampling: SamplingConfig,
              max_samples: int) -> tuple[list[dict[str, Any]], Path | None]:
        rows: list[dict[str, Any]] = []
        base_dir: Path | None = None
        if uri.startswith("s3://"):
            bucket, prefix = MinioStorage.parse_uri(uri)
            dest = work / "dataset"
            names = storage.download_prefix(bucket, prefix, dest)
            logger.info("[TRAINER VLM] downloaded dataset objects=%d", len(names))
            base_dir = dest
            _extract_archives(dest)   # 支持 zip 归档内的清单/图像
            all_files = [p.relative_to(dest).as_posix() for p in dest.rglob("*") if p.is_file()]
            text_file = _pick_text_file(dest, all_files)
            if text_file is not None:
                _read_text_rows(text_file, rows, sampling=sampling, max_samples=max_samples)
            else:
                parquet = _pick_parquet_files(dest, all_files)
                if parquet:
                    rows = _load_parquet_rows(parquet)
                else:
                    # 无清单：从图像文件合成样本（文本留空，供最小冒烟）
                    images = [n for n in all_files if n.lower().endswith(_IMAGE_EXTS)]
                    if not images:
                        raise ValueError(f"多模态数据集未找到清单/图像文件: {names}")
                    rows = [{"image": n, "text": ""} for n in images]
                    logger.info("[TRAINER VLM] no manifest; synthesized rows from images=%d", len(images))
        else:
            base_dir = Path(uri).parent
            _read_text_rows(Path(uri), rows, sampling=sampling, max_samples=max_samples)
        return rows, base_dir

    def load(self, *, uri: str, storage: Any, work: Path, sampling: SamplingConfig,
             max_samples: int, stream_threshold: int) -> tuple[list[str], dict[str, Any]]:
        records, info = self.load_records(uri=uri, storage=storage, work=work, sampling=sampling,
                                          max_samples=max_samples, stream_threshold=stream_threshold)
        return [r.get("text", "") for r in records], info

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


register(DATASET_LOADER, "multimodal")(MultimodalDatasetLoader())
