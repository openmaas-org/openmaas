# AI-MaaS - AI Model as a Service Platform
# Copyright (c) 2026 清如许 <solomonxu@163.com>
# SPDX-License-Identifier: Apache-2.0

"""视频问答（video-vqa）数据集加载器：帧序列 + question/answer（模态 ``video``）。

支持形态：
1. **帧清单 jsonl**（推荐，无需 av）：``{"frames": ["a/0.jpg", ...], "question": "...", "answer": "..."}``；
2. **视频 + QA**：``{"video": "a.mp4", "question": "...", "answer": "..."}``，按 ``num_frames`` 抽帧（需 av）。

输出记录：``{"id", "frames": [本地路径...], "question", "answer"}``。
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
_VIDEO_EXTS = (".mp4", ".mkv", ".mov", ".avi", ".webm", ".m4v")
_QA_KEYS = ("question", "q", "prompt", "query")
_ANS_KEYS = ("answer", "a", "response", "label")


def _pick(keys: tuple[str, ...], row: dict[str, Any]) -> Any:
    for k in keys:
        v = row.get(k)
        if v not in (None, "", []):
            return v
    return None


def decode_frames(video: Path, num_frames: int, out_dir: Path) -> list[str]:
    """按均匀采样把视频解码为 JPG 帧（需 av）。"""
    try:
        import av  # noqa: PLC0415
    except ImportError as exc:  # pragma: no cover - 依赖缺失分支
        raise RuntimeError("视频 QA 清单含视频文件：当前镜像缺少 av，请改用帧清单") from exc
    from PIL import Image  # noqa: PLC0415

    out_dir.mkdir(parents=True, exist_ok=True)
    paths: list[str] = []
    with av.open(str(video)) as container:
        stream = container.streams.video[0] if container.streams.video else None
        total = int(getattr(stream, "frames", 0) or 0) if stream is not None else 0
        wanted = set()
        if total > 0:
            wanted = {round(i * (total - 1) / max(1, num_frames - 1)) for i in range(num_frames)}
        kept: dict[int, Any] = {}
        for i, frame in enumerate(container.decode(video=0)):
            if wanted:
                if i in wanted:
                    kept[i] = frame.to_ndarray(format="rgb24")
                if wanted and i >= max(wanted):
                    break
            elif len(kept) < 256:                     # 总帧数未知：上限 256 帧（避免长视频内存爆）
                kept[len(kept)] = frame.to_ndarray(format="rgb24")
    if not kept:
        return []
    keys = sorted(kept)
    idxs = [keys[round(i * (len(keys) - 1) / max(1, num_frames - 1))] for i in range(num_frames)]
    for i, idx in enumerate(idxs):
        dst = out_dir / f"{video.stem}_{i:03d}.jpg"
        Image.fromarray(kept[idx]).save(dst, quality=90)
        paths.append(str(dst))
    return paths


def _frames_of(row: dict[str, Any], root: Path, work: Path, num_frames: int) -> list[str]:
    """解析帧列表或视频文件为本地帧路径。"""
    frames = row.get("frames") or row.get("images")
    if isinstance(frames, list) and frames:
        out = []
        for f in frames:
            p = Path(str(f))
            out.append(str(p if p.is_absolute() else (root / p).resolve()))
        return out
    video = row.get("video") or row.get("video_path")
    if video in (None, ""):
        return []
    p = Path(str(video))
    p = p if p.is_absolute() else (root / p).resolve()
    if not p.exists() or p.suffix.lower() in _IMG_EXTS:
        return [str(p)] if p.exists() else []
    return decode_frames(p, num_frames, work / "decoded" / p.stem)


def parse_manifest(path: Path, root: Path, work: Path, num_frames: int) -> list[dict[str, Any]]:
    """jsonl → 记录。"""
    records: list[dict[str, Any]] = []
    for line in path.read_text(encoding="utf-8", errors="ignore").splitlines():
        line = line.strip()
        if not line:
            continue
        try:
            row = json.loads(line)
        except json.JSONDecodeError:
            continue
        question = _pick(_QA_KEYS, row)
        answer = _pick(_ANS_KEYS, row)
        frames = _frames_of(row, root, work, num_frames)
        if question in (None, "") or answer in (None, "") or not frames:
            continue
        records.append({"id": str(row.get("id") or f"qa-{len(records)}"),
                        "frames": frames, "question": str(question), "answer": str(answer)})
    return records


@register(DATASET_LOADER, "video-vqa")
class VideoVqaDatasetLoader:
    """视频问答加载器（name="video-vqa"）。"""

    name = "video-vqa"

    def _records(self, uri: str, storage: Any, work: Path, num_frames: int) -> list[dict[str, Any]]:
        if uri.startswith("s3://"):
            bucket, prefix = MinioStorage.parse_uri(uri)
            dest = work / "dataset"
            names = storage.download_prefix(bucket, prefix, dest)
            logger.info("[TRAINER VQA] downloaded dataset objects=%d", len(names))
            root = dest
        else:
            root = Path(uri)
        records: list[dict[str, Any]] = []
        for manifest in sorted(root.rglob("*.jsonl")):
            records.extend(parse_manifest(manifest, manifest.parent, work, num_frames))
        return records

    def load(self, *, uri: str, storage: Any, work: Path, sampling: SamplingConfig,
             max_samples: int, stream_threshold: int) -> tuple[list[str], dict[str, Any]]:
        records, info = self.load_records(uri=uri, storage=storage, work=work, sampling=sampling,
                                          max_samples=max_samples, stream_threshold=stream_threshold)
        return [r["id"] for r in records], info

    def load_records(self, *, uri: str, storage: Any, work: Path, sampling: SamplingConfig,
                     max_samples: int, stream_threshold: int) -> tuple[list[dict[str, Any]], dict[str, Any]]:
        import os  # noqa: PLC0415

        num_frames = int(os.environ.get("MAAS_VIDEO_VQA_FRAMES", "8") or 8)
        records = self._records(uri, storage, work, num_frames)
        if not records:
            raise ValueError("视频问答数据集为空（需帧清单 jsonl 或 视频+Q/A）")
        sampled, info = apply_sampling(records, sampling)
        if max_samples and len(sampled) > max_samples:
            sampled = sampled[:max_samples]
            info["sampledSamples"] = len(sampled)
            info["sampleRatio"] = (round(len(sampled) / info["totalSamples"], 6)
                                   if info["totalSamples"] else 0.0)
        info["maxSamplesCap"] = max_samples or None
        info["videos"] = len({tuple(r["frames"]) for r in sampled})
        return sampled, info

    def load_rows(self, *, uri: str, storage: Any, work: Path) -> list[dict[str, Any]]:
        import os  # noqa: PLC0415

        return self._records(uri, storage, work,
                             int(os.environ.get("MAAS_VIDEO_VQA_FRAMES", "8") or 8))


register(DATASET_LOADER, "video-vqa")(VideoVqaDatasetLoader())
