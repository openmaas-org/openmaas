# AI-MaaS - AI Model as a Service Platform
# Copyright (c) 2026 清如许 <solomonxu@163.com>
# SPDX-License-Identifier: Apache-2.0

"""点云（pointcloud）数据集加载器：PointNet++ 分类（模态 ``3d``）。

支持形态：
1. **npy 捆绑**（如 point-cloud-mnist）：``data/X_train.npy`` + ``y_train.npy``（及 test）；
   记录仅存 ``bundle/index/label``，策略侧 mmap 懒加载；
2. **parquet**（如 modelnet40-2048）：列 ``inputs``（点序列）+ ``label``；
   载入时一次性物化为 npy 捆绑（避免逐条随机访问 parquet）；
3. **jsonl / 目录分类**：``{"points": "<.npy|.txt|.ply|.pcd>", "label": "chair"}`` 或
   ``<root>/<label>/*.npy``。

输出记录：``{"id","label","bundle"?, "index"?, "path"?, "dim"?}``。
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

_POINTS_KEYS = ("points", "pointcloud", "cloud", "xyz", "data")
_LABEL_KEYS = ("label", "class", "category", "target", "y")
_PC_EXTS = (".npy", ".txt", ".ply", ".pcd", ".xyz")


def _pick(keys: tuple[str, ...], row: dict[str, Any]) -> Any:
    for k in keys:
        v = row.get(k)
        if v not in (None, "", []):
            return v
    return None


def _bundle_pairs(root: Path) -> list[tuple[Path, Path, str]]:
    """在目录中寻找 ``X_*.npy`` 与其同名 ``y_*.npy``（返回 (X, y, split)）。"""
    pairs: list[tuple[Path, Path, str]] = []
    for x in sorted(root.rglob("X_*.npy")):
        suffix = x.stem[2:]                       # X_train -> train
        y = x.with_name(f"y_{suffix}.npy")
        if y.exists():
            pairs.append((x, y, suffix or x.parent.name))
    return pairs


def bundle_records(root: Path, split: str | None = None) -> list[dict[str, Any]]:
    """npy 捆绑 → 记录（读取形状与标签，点数据 mmap 懒加载）。"""
    import numpy as np  # noqa: PLC0415

    out: list[dict[str, Any]] = []
    for x_path, y_path, name in _bundle_pairs(root):
        if split and split != name:
            continue
        x = np.load(x_path, mmap_mode="r")
        y = np.load(y_path, mmap_mode="r")
        dim = int(x.shape[-1])
        for i, label in enumerate(y):
            out.append({"id": f"{name}-{i}", "bundle": str(x_path), "index": i,
                        "label": str(int(label)), "dim": dim, "split": name})
    return out


def parse_manifest(path: Path, root: Path) -> list[dict[str, Any]]:
    """jsonl 清单 → 记录（points 路径 + label）。"""
    records: list[dict[str, Any]] = []
    for line in path.read_text(encoding="utf-8", errors="ignore").splitlines():
        line = line.strip()
        if not line:
            continue
        try:
            row = json.loads(line)
        except json.JSONDecodeError:
            continue
        points = _pick(_POINTS_KEYS, row)
        label = _pick(_LABEL_KEYS, row)
        if points in (None, "") or label in (None, ""):
            continue
        p = Path(str(points))
        p = p if p.is_absolute() else (root / p).resolve()
        records.append({"id": str(row.get("id") or f"{label}-{len(records)}"),
                        "path": str(p), "label": str(label)})
    return records


def scan_dirs(root: Path) -> list[dict[str, Any]]:
    """目录分类：``<root>/<label>/*.npy|.txt|.ply|.pcd``。"""
    records: list[dict[str, Any]] = []
    for label_dir in sorted(p for p in root.iterdir() if p.is_dir()):
        for f in sorted(label_dir.rglob("*")):
            if f.is_file() and f.suffix.lower() in _PC_EXTS:
                records.append({"id": f"{label_dir.name}-{f.stem}", "path": str(f),
                                "label": label_dir.name})
    return records


def materialize_parquet(files: list[Path], out_dir: Path) -> list[dict[str, Any]]:
    """parquet（inputs/label）→ npy 捆绑（每文件一个 split），复用捆绑加载。"""
    import numpy as np  # noqa: PLC0415
    import pyarrow.parquet as pq  # noqa: PLC0415

    out_dir.mkdir(parents=True, exist_ok=True)
    for f in files:
        split = f.stem.split("-")[0] or f.stem        # train-00000... -> train
        pf = pq.ParquetFile(f)
        total = int(pf.metadata.num_rows or 0)
        first = next(pf.iter_batches(batch_size=1, columns=["inputs", "label"]))
        shape = np.asarray(first.column("inputs").to_pylist()[0]).shape
        pts = np.empty((total, *shape), dtype="float32")     # 预分配，避免整表+列表双份
        labels = np.empty(total, dtype="int64")
        pos = 0
        for batch in pf.iter_batches(batch_size=512, columns=["inputs", "label"]):
            chunk = np.asarray(batch.column("inputs").to_pylist(), dtype="float32")
            n = int(chunk.shape[0])
            pts[pos:pos + n] = chunk
            labels[pos:pos + n] = np.asarray(batch.column("label").to_pylist(), dtype="int64")
            pos += n
            del chunk
        np.save(out_dir / f"X_{split}.npy", pts)
        np.save(out_dir / f"y_{split}.npy", labels)
        logger.info("[TRAINER 3D] parquet materialized split=%s samples=%d shape=%s",
                    split, labels.shape[0], pts.shape)
        del pts, labels
    return bundle_records(out_dir)


def collect(root: Path, work: Path) -> list[dict[str, Any]]:
    """统一入口：parquet → npy 捆绑 → jsonl/目录分类。"""
    records = bundle_records(root)
    if records:
        return records
    parquets = sorted(root.rglob("*.parquet"))
    if parquets:
        return materialize_parquet(parquets, work / "pointcloud_npy")
    for manifest in sorted(root.rglob("*.jsonl")):
        records.extend(parse_manifest(manifest, manifest.parent))
    if not records:
        records = scan_dirs(root)
    return records


@register(DATASET_LOADER, "pointcloud")
class PointCloudDatasetLoader:
    """点云加载器（name="pointcloud"）。"""

    name = "pointcloud"

    def _records(self, uri: str, storage: Any, work: Path) -> list[dict[str, Any]]:
        if uri.startswith("s3://"):
            bucket, prefix = MinioStorage.parse_uri(uri)
            dest = work / "dataset"
            names = storage.download_prefix(bucket, prefix, dest)
            logger.info("[TRAINER 3D] downloaded dataset objects=%d", len(names))
            return collect(dest, work)
        return collect(Path(uri), work)

    def load(self, *, uri: str, storage: Any, work: Path, sampling: SamplingConfig,
             max_samples: int, stream_threshold: int) -> tuple[list[str], dict[str, Any]]:
        records, info = self.load_records(uri=uri, storage=storage, work=work, sampling=sampling,
                                          max_samples=max_samples, stream_threshold=stream_threshold)
        return [r["id"] for r in records], info

    def load_records(self, *, uri: str, storage: Any, work: Path, sampling: SamplingConfig,
                     max_samples: int, stream_threshold: int) -> tuple[list[dict[str, Any]], dict[str, Any]]:
        records = self._records(uri, storage, work)
        if not records:
            raise ValueError("点云数据集为空（需 npy 捆绑 / parquet(inputs,label) / jsonl / 目录分类）")
        sampled, info = apply_sampling(records, sampling)
        if max_samples and len(sampled) > max_samples:
            sampled = sampled[:max_samples]
            info["sampledSamples"] = len(sampled)
            info["sampleRatio"] = (round(len(sampled) / info["totalSamples"], 6)
                                   if info["totalSamples"] else 0.0)
        info["maxSamplesCap"] = max_samples or None
        info["classes"] = len({r["label"] for r in sampled})
        return sampled, info

    def load_rows(self, *, uri: str, storage: Any, work: Path) -> list[dict[str, Any]]:
        return self._records(uri, storage, work)


register(DATASET_LOADER, "pointcloud")(PointCloudDatasetLoader())
