# AI-MaaS - AI Model as a Service Platform
# Copyright (c) 2026 清如许 <solomonxu@163.com>
# SPDX-License-Identifier: Apache-2.0

"""视频分类数据集加载器（video-class）：jsonl 清单或 dir-per-class。

- jsonl 清单：每行 ``{"video":"videos/a.mp4","label":"walk"}``；
- dir 目录：``<root>/<class>/<video>``。

输出记录：``{"video_path": 本地绝对路径, "label": 类别字符串}``（解码与抽帧由策略完成）。
"""

from __future__ import annotations

import json
import logging
from pathlib import Path
from typing import Any

from maas_runtime.storage import MinioStorage
from model_trainer.config.registry import DATASET_LOADER, register
from model_trainer.training.sampling import SamplingConfig, apply_sampling

logger = logging.getLogger(__name__)

_VIDEO_EXTS = (".mp4", ".mkv", ".mov", ".avi", ".webm", ".m4v", ".mpg", ".mpeg")
_LABEL_KEYS = ("label", "class", "category", "action", "target", "y")
_VIDEO_KEYS = ("video", "path", "file", "video_path", "clip")


def _pick(keys: tuple[str, ...], row: dict[str, Any]) -> Any:
    for k in keys:
        if row.get(k) not in (None, ""):
            return row[k]
    return None


def parse_manifest(path: Path, root: Path) -> list[dict[str, Any]]:
    rows: list[dict[str, Any]] = []
    for line in path.read_text(encoding="utf-8", errors="ignore").splitlines():
        line = line.strip()
        if not line:
            continue
        try:
            obj = json.loads(line)
        except json.JSONDecodeError:
            continue
        video = _pick(_VIDEO_KEYS, obj)
        label = _pick(_LABEL_KEYS, obj)
        if video in (None, "") or label in (None, ""):
            continue
        rows.append({"video_path": str((root / str(video)).resolve()), "label": str(label)})
    return rows


def scan_class_dirs(root: Path) -> list[dict[str, Any]]:
    rows: list[dict[str, Any]] = []
    for child in sorted(root.iterdir()):
        if not child.is_dir():
            continue
        for f in sorted(child.rglob("*")):
            if f.is_file() and f.suffix.lower() in _VIDEO_EXTS:
                rows.append({"video_path": str(f.resolve()), "label": child.name})
    return rows


def collect(root: Path) -> list[dict[str, Any]]:
    """优先清单（*.jsonl），否则按目录结构扫描。"""
    for m in sorted(root.glob("*.jsonl")) + sorted(root.glob("**/*.jsonl")):
        rows = parse_manifest(m, root)
        if rows:
            return rows
    return scan_class_dirs(root)


@register(DATASET_LOADER, "video-class")
class VideoClassDatasetLoader:
    """视频分类加载器（name="video-class"）。"""

    name = "video-class"

    def _rows(self, uri: str, storage: Any, work: Path) -> list[dict[str, Any]]:
        if uri.startswith("s3://"):
            bucket, prefix = MinioStorage.parse_uri(uri)
            dest = work / "dataset"
            names = storage.download_prefix(bucket, prefix, dest)
            logger.info("[TRAINER VIDEO] downloaded dataset objects=%d", len(names))
            return collect(dest)
        return collect(Path(uri))

    def load(self, *, uri: str, storage: Any, work: Path, sampling: SamplingConfig,
             max_samples: int, stream_threshold: int) -> tuple[list[str], dict[str, Any]]:
        records, info = self.load_records(uri=uri, storage=storage, work=work, sampling=sampling,
                                          max_samples=max_samples, stream_threshold=stream_threshold)
        return [r["video_path"] for r in records], info

    def load_records(self, *, uri: str, storage: Any, work: Path, sampling: SamplingConfig,
                     max_samples: int, stream_threshold: int) -> tuple[list[dict[str, Any]], dict[str, Any]]:
        rows = self._rows(uri, storage, work)
        if not rows:
            raise ValueError("视频数据集为空（需 jsonl 清单或 dir-per-class 结构）")
        sampled, info = apply_sampling(rows, sampling)
        if max_samples and len(sampled) > max_samples:
            sampled = sampled[:max_samples]
            info["sampledSamples"] = len(sampled)
            info["sampleRatio"] = (round(len(sampled) / info["totalSamples"], 6)
                                   if info["totalSamples"] else 0.0)
        info["maxSamplesCap"] = max_samples or None
        info["classes"] = len({r["label"] for r in sampled})
        return sampled, info

    def load_rows(self, *, uri: str, storage: Any, work: Path) -> list[dict[str, Any]]:
        return self._rows(uri, storage, work)


register(DATASET_LOADER, "video-class")(VideoClassDatasetLoader())
