# AI-MaaS - AI Model as a Service Platform
# Copyright (c) 2026 清如许 <solomonxu@163.com>
# SPDX-License-Identifier: Apache-2.0

"""视频对（video-pair）数据集加载器：源视频 → 目标视频配对（V2V，如超分/复原）。

支持两种形态：

1. **REDS 风格 zip 对**（默认，无需 ``av``）：根目录含 ``*blur*``（源）与 ``*sharp*``（目标）
   两个 zip；zip 内帧按**相同相对路径**配对（如
   ``val_blur_bicubic/val/000/00000000/00000000.png`` ↔ 同名的 sharp），
   按 clip 目录分组；**仅解压采样后的 clip**（省时省空间）。
2. **jsonl 清单**：每行 ``{"source": <视频|目录|帧列表>, "target": <同上>}``。
   视频文件解码需要运行镜像提供 ``av``（扩散镜像不含 av 时会给出明确报错）。

输出记录：``{"id": clip, "source": [帧路径...], "target": [帧路径...]}``（按文件名排序）。
"""

from __future__ import annotations

import json
import logging
import zipfile
from pathlib import Path
from typing import Any

from maas_runtime.storage import MinioStorage
from model_trainer.config.registry import DATASET_LOADER, register
from model_trainer.training.sampling import SamplingConfig, apply_sampling

logger = logging.getLogger(__name__)

_IMG_EXTS = (".png", ".jpg", ".jpeg", ".webp", ".bmp")
_VIDEO_EXTS = (".mp4", ".mkv", ".mov", ".avi", ".webm", ".m4v")
_SRC_KEYS = ("source", "src", "input", "low", "blur", "reference")
_TGT_KEYS = ("target", "tgt", "output", "high", "sharp", "edited")
_MAX_FRAMES_CAP = 64
_NOISE_DIRS = ("blur", "sharp")


def _pick(keys: tuple[str, ...], row: dict[str, Any]) -> Any:
    """按候选键取值（忽略空值）。"""
    for k in keys:
        v = row.get(k)
        if v not in (None, "", []):
            return v
    return None


def _is_image(name: str) -> bool:
    """是否图片扩展名。"""
    return Path(name).suffix.lower() in _IMG_EXTS


def _clip_key(entry: str) -> str:
    """zip 内条目 → clip 键：去掉文件名与 blur/sharp 标记目录（跨 zip 可比）。

    例：``val/val_blur_bicubic/X4/027/00000044.png`` → ``val/X4/027``。
    """
    parts = [p for p in entry.split("/")[:-1] if not any(t in p.lower() for t in _NOISE_DIRS)]
    return "/".join(parts)


def zip_clip_index(zip_path: Path) -> dict[str, list[str]]:
    """扫描 zip 中央目录：clip 键 → 帧条目列表（图片，按名排序）。"""
    index: dict[str, list[str]] = {}
    with zipfile.ZipFile(zip_path) as zf:
        for info in zf.infolist():
            name = info.filename
            if info.is_dir() or not _is_image(name):
                continue
            index.setdefault(_clip_key(name), []).append(name)
    return {k: sorted(v) for k, v in index.items()}


def find_zip_pair(root: Path) -> tuple[Path, Path] | None:
    """在目录中寻找 ``*blur*``（源）与 ``*sharp*``（目标）zip 对。"""
    zips = sorted(root.rglob("*.zip"))
    src = next((z for z in zips if "blur" in z.name.lower()), None)
    tgt = next((z for z in zips if "sharp" in z.name.lower()), None)
    if src and tgt:
        return src, tgt
    return None


def pair_clips(src_index: dict[str, list[str]],
               tgt_index: dict[str, list[str]]) -> dict[str, list[tuple[str, str]]]:
    """按 clip 键与文件名配对（源帧, 目标帧）。"""
    paired: dict[str, list[tuple[str, str]]] = {}
    for clip, src_entries in src_index.items():
        by_name = {Path(e).name: e for e in tgt_index.get(clip, [])}
        frames = [(e, by_name[Path(e).name]) for e in src_entries if Path(e).name in by_name]
        if frames:
            paired[clip] = frames
    return paired


def extract_clip(zip_src: Path, zip_tgt: Path, frames: list[tuple[str, str]],
                 out_dir: Path) -> tuple[list[str], list[str]]:
    """解压一个 clip 的源/目标帧，返回本地路径列表。"""
    src_dir = out_dir / "source"
    tgt_dir = out_dir / "target"
    src_dir.mkdir(parents=True, exist_ok=True)
    tgt_dir.mkdir(parents=True, exist_ok=True)
    out_src: list[str] = []
    out_tgt: list[str] = []
    with zipfile.ZipFile(zip_src) as zs, zipfile.ZipFile(zip_tgt) as zt:
        for s_entry, t_entry in frames:
            s_path = src_dir / Path(s_entry).name
            t_path = tgt_dir / Path(t_entry).name
            if not s_path.exists():
                s_path.write_bytes(zs.read(s_entry))
            if not t_path.exists():
                t_path.write_bytes(zt.read(t_entry))
            out_src.append(str(s_path))
            out_tgt.append(str(t_path))
    return out_src, out_tgt


def _cap_frames(paths: list[str], max_frames: int) -> list[str]:
    """均匀下采样帧列表到 max_frames。"""
    if max_frames <= 0 or len(paths) <= max_frames:
        return paths
    step = max(1, len(paths) // max_frames)
    return paths[::step][:max_frames]


def collect_zips(root: Path, work: Path, max_frames: int) -> list[dict[str, Any]]:
    """REDS 风格 zip 对：扫描 → 分组配对 → 逐 clip 解压。"""
    pair = find_zip_pair(root)
    if pair is None:
        return []
    zip_src, zip_tgt = pair
    paired = pair_clips(zip_clip_index(zip_src), zip_clip_index(zip_tgt))
    records: list[dict[str, Any]] = []
    for clip in sorted(paired):
        out_dir = work / "frames" / clip.replace("/", "_")
        src, tgt = extract_clip(zip_src, zip_tgt, paired[clip], out_dir)
        n = min(len(src), len(tgt))
        records.append({"id": clip, "source": _cap_frames(src[:n], max_frames),
                        "target": _cap_frames(tgt[:n], max_frames)})
    return records


def _frames_from_entry(entry: Any, root: Path, work: Path, tag: str) -> list[str]:
    """把清单条目解析为帧文件列表（视频→解码落盘；目录→列图片；列表→展开）。"""
    if isinstance(entry, list):
        out: list[str] = []
        for i, item in enumerate(entry):
            out.extend(_frames_from_entry(item, root, work, f"{tag}_{i}"))
        return out
    path = (root / str(entry)).resolve() if not Path(str(entry)).is_absolute() else Path(str(entry))
    if path.is_dir():
        return [str(p) for p in sorted(path.iterdir()) if p.is_file() and _is_image(p.name)]
    if path.suffix.lower() in _VIDEO_EXTS:
        return _decode_video(path, work / f"decoded_{tag}")
    return [str(path)]


def _decode_video(video: Path, out_dir: Path) -> list[str]:
    """解码视频为 PNG 帧（需 av；缺失时给出明确错误）。"""
    try:
        import av  # noqa: PLC0415
    except ImportError as exc:  # pragma: no cover - 依赖缺失分支
        raise RuntimeError("视频对清单含视频文件：当前镜像缺少 av，"
                           "请改用 zip 帧形态或使用含 av 的训练镜像") from exc
    from PIL import Image  # noqa: PLC0415

    out_dir.mkdir(parents=True, exist_ok=True)
    frames: list[str] = []
    with av.open(str(video)) as container:
        for idx, frame in enumerate(container.decode(video=0)):
            img = Image.fromarray(frame.to_ndarray(format="rgb24"))
            dst = out_dir / f"{idx:06d}.png"
            img.save(dst)
            frames.append(str(dst))
    return frames


def parse_manifest(path: Path, root: Path, work: Path) -> list[dict[str, Any]]:
    """解析 jsonl 清单为记录列表（帧路径解析）。"""
    records: list[dict[str, Any]] = []
    for i, line in enumerate(path.read_text(encoding="utf-8", errors="ignore").splitlines()):
        line = line.strip()
        if not line:
            continue
        try:
            row = json.loads(line)
        except json.JSONDecodeError:
            continue
        src = _pick(_SRC_KEYS, row)
        tgt = _pick(_TGT_KEYS, row)
        if src in (None, "") or tgt in (None, ""):
            continue
        src_frames = _frames_from_entry(src, root, work, f"s{i}")
        tgt_frames = _frames_from_entry(tgt, root, work, f"t{i}")
        n = min(len(src_frames), len(tgt_frames))
        if n == 0:
            continue
        records.append({"id": str(row.get("id") or i), "source": src_frames[:n],
                        "target": tgt_frames[:n]})
    return records


def collect(root: Path, work: Path, max_frames: int = 0) -> list[dict[str, Any]]:
    """统一入口：优先 zip 对，其次 jsonl 清单。"""
    records = collect_zips(root, work, max_frames)
    if records:
        return records
    manifests = sorted(p for p in root.rglob("*.jsonl"))
    for manifest in manifests:
        records.extend(parse_manifest(manifest, manifest.parent, work))
    if max_frames > 0:
        for rec in records:
            rec["source"] = _cap_frames(rec["source"], max_frames)
            rec["target"] = _cap_frames(rec["target"], max_frames)
    return records


@register(DATASET_LOADER, "video-pair")
class VideoPairDatasetLoader:
    """视频对加载器（name="video-pair"）。"""

    name = "video-pair"

    def _records(self, uri: str, storage: Any, work: Path, max_frames: int) -> list[dict[str, Any]]:
        if uri.startswith("s3://"):
            bucket, prefix = MinioStorage.parse_uri(uri)
            dest = work / "dataset"
            names = storage.download_prefix(bucket, prefix, dest)
            logger.info("[TRAINER V2V] downloaded dataset objects=%d", len(names))
            return collect(dest, work, max_frames)
        return collect(Path(uri), work, max_frames)

    def load(self, *, uri: str, storage: Any, work: Path, sampling: SamplingConfig,
             max_samples: int, stream_threshold: int) -> tuple[list[str], dict[str, Any]]:
        records, info = self.load_records(uri=uri, storage=storage, work=work, sampling=sampling,
                                          max_samples=max_samples, stream_threshold=stream_threshold)
        return [r["id"] for r in records], info

    def load_records(self, *, uri: str, storage: Any, work: Path, sampling: SamplingConfig,
                     max_samples: int, stream_threshold: int) -> tuple[list[dict[str, Any]], dict[str, Any]]:
        records = self._records(uri, storage, work, _MAX_FRAMES_CAP)
        records = [r for r in records if len(r["source"]) > 0 and len(r["target"]) > 0]
        if not records:
            raise ValueError("视频对数据集为空（需 REDS 风格 blur/sharp zip 或 source/target 清单）")
        sampled, info = apply_sampling(records, sampling)
        if max_samples and len(sampled) > max_samples:
            sampled = sampled[:max_samples]
            info["sampledSamples"] = len(sampled)
            info["sampleRatio"] = (round(len(sampled) / info["totalSamples"], 6)
                                   if info["totalSamples"] else 0.0)
        info["maxSamplesCap"] = max_samples or None
        info["clips"] = len(sampled)
        return sampled, info

    def load_rows(self, *, uri: str, storage: Any, work: Path) -> list[dict[str, Any]]:
        return self._records(uri, storage, work, _MAX_FRAMES_CAP)


register(DATASET_LOADER, "video-pair")(VideoPairDatasetLoader())
