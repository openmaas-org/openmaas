# AI-MaaS - AI Model as a Service Platform
# Copyright (c) 2026 清如许 <solomonxu@163.com>
# SPDX-License-Identifier: Apache-2.0

"""多视图（multi-view）数据集加载器：物体多视角图集（image-to-3D / 新视角合成）。

清单形态（jsonl，行按 object 分组）：
- 逐视图行：``{"object":"obj1","image":"obj1/v000.png","azimuth":0}``
- 或聚合行：``{"object":"obj1","views":["obj1/v000.png","obj1/v030.png", ...]}``

输出记录：``{"object": id, "views": [本地绝对路径...]}``（按 azimuth 或文件名排序）。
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

_IMG_EXTS = (".png", ".jpg", ".jpeg", ".webp", ".bmp")
_VIEW_KEYS = ("image", "img", "path", "file", "view")
_OBJ_KEYS = ("object", "obj", "id", "instance", "scene")


def _pick(keys: tuple[str, ...], row: dict[str, Any]) -> Any:
    for k in keys:
        if row.get(k) not in (None, ""):
            return row[k]
    return None


def parse_manifest(path: Path, root: Path) -> dict[str, list[str]]:
    """解析清单为 object → 视图路径列表（逐视图/聚合两种形态）。"""
    grouped: dict[str, list[tuple[float, str]]] = {}
    for line in path.read_text(encoding="utf-8", errors="ignore").splitlines():
        line = line.strip()
        if not line:
            continue
        try:
            obj = json.loads(line)
        except json.JSONDecodeError:
            continue
        oid = _pick(_OBJ_KEYS, obj) or "default"
        views = obj.get("views")
        if isinstance(views, list) and views:
            for idx, v in enumerate(views):
                grouped.setdefault(str(oid), []).append((float(idx), str((root / str(v)).resolve())))
            continue
        image = _pick(_VIEW_KEYS, obj)
        if image in (None, ""):
            continue
        az = obj.get("azimuth", obj.get("angle"))
        try:
            order = float(az)
        except (TypeError, ValueError):
            order = float(len(grouped.get(str(oid), [])))
        grouped.setdefault(str(oid), []).append((order, str((root / str(image)).resolve())))
    return {k: [p for _, p in sorted(v, key=lambda x: x[0])] for k, v in grouped.items()}


def scan_dirs(root: Path) -> dict[str, list[str]]:
    """无清单：每个一级子目录视为一个物体的多视图。"""
    out: dict[str, list[str]] = {}
    for child in sorted(root.iterdir()):
        if not child.is_dir():
            continue
        views = sorted(str(p.resolve()) for p in child.rglob("*")
                       if p.is_file() and p.suffix.lower() in _IMG_EXTS)
        if views:
            out[child.name] = views
    return out


def collect(root: Path) -> dict[str, list[str]]:
    for m in sorted(root.glob("*.jsonl")) + sorted(root.glob("**/*.jsonl")):
        grouped = parse_manifest(m, root)
        if grouped:
            return grouped
    return scan_dirs(root)


@register(DATASET_LOADER, "multiview")
class MultiViewDatasetLoader:
    """多视图加载器（name="multiview"）。"""

    name = "multiview"

    def _objects(self, uri: str, storage: Any, work: Path) -> list[dict[str, Any]]:
        if uri.startswith("s3://"):
            bucket, prefix = MinioStorage.parse_uri(uri)
            dest = work / "dataset"
            names = storage.download_prefix(bucket, prefix, dest)
            logger.info("[TRAINER 3D] downloaded dataset objects=%d", len(names))
            grouped = collect(dest)
        else:
            grouped = collect(Path(uri))
        return [{"object": k, "views": v} for k, v in grouped.items()]

    def load(self, *, uri: str, storage: Any, work: Path, sampling: SamplingConfig,
             max_samples: int, stream_threshold: int) -> tuple[list[str], dict[str, Any]]:
        records, info = self.load_records(uri=uri, storage=storage, work=work, sampling=sampling,
                                          max_samples=max_samples, stream_threshold=stream_threshold)
        return [r["object"] for r in records], info

    def load_records(self, *, uri: str, storage: Any, work: Path, sampling: SamplingConfig,
                     max_samples: int, stream_threshold: int) -> tuple[list[dict[str, Any]], dict[str, Any]]:
        rows = self._objects(uri, storage, work)
        rows = [r for r in rows if len(r["views"]) >= 2]      # 至少两视图可用于 ref/target
        if not rows:
            raise ValueError("多视图数据集为空（每个物体需≥2 个视图）")
        sampled, info = apply_sampling(rows, sampling)
        if max_samples and len(sampled) > max_samples:
            sampled = sampled[:max_samples]
            info["sampledSamples"] = len(sampled)
            info["sampleRatio"] = (round(len(sampled) / info["totalSamples"], 6)
                                   if info["totalSamples"] else 0.0)
        info["maxSamplesCap"] = max_samples or None
        info["objects"] = len(sampled)
        return sampled, info

    def load_rows(self, *, uri: str, storage: Any, work: Path) -> list[dict[str, Any]]:
        return self._objects(uri, storage, work)


register(DATASET_LOADER, "multiview")(MultiViewDatasetLoader())
