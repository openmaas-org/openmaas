# AI-MaaS - AI Model as a Service Platform
# Copyright (c) 2026 清如许 <solomonxu@163.com>
# SPDX-License-Identifier: Apache-2.0

"""机器人演示数据集加载器（robot，行为克隆 MVP）。

支持平台原生 JSONL / Parquet，逐时间步一行：

    {"episode_id": "demo-1", "step": 0, "state": [...], "action": [...],
     "image": "frames/demo-1/0000.jpg", "language": "pick up"}

图像可选；路径相对于数据集根目录。采样以 **episode** 为单位，避免同一演示被切到
训练/验证两侧造成时间步泄漏。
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

_STATE_KEYS = ("state", "observation.state", "observation_state", "obs")
_ACTION_KEYS = ("action", "actions", "target_action")
_EPISODE_KEYS = ("episode_id", "episode", "demo_id", "trajectory_id")
_STEP_KEYS = ("step", "frame_id", "index", "t")
_IMAGE_KEYS = ("image", "image_path", "observation.image", "observation_image", "frame")
_LANGUAGE_KEYS = ("language", "instruction", "task", "prompt")


def _pick(row: dict[str, Any], keys: tuple[str, ...]) -> Any:
    for key in keys:
        if row.get(key) not in (None, ""):
            return row[key]
    return None


def _as_vector(value: Any, field: str, row_id: str) -> list[float]:
    """把 list/tuple/numpy/JSON 字符串统一成 float 向量。"""
    if isinstance(value, str):
        try:
            value = json.loads(value)
        except json.JSONDecodeError as ex:
            raise ValueError(f"{row_id}: {field} 不是合法 JSON 数组") from ex
    if hasattr(value, "tolist"):
        value = value.tolist()
    if not isinstance(value, (list, tuple)) or not value:
        raise ValueError(f"{row_id}: {field} 必须是非空数组")
    out: list[float] = []
    for item in value:
        try:
            out.append(float(item))
        except (TypeError, ValueError) as ex:
            raise ValueError(f"{row_id}: {field} 含非数值元素") from ex
    return out


def _read_jsonl(path: Path) -> list[dict[str, Any]]:
    rows: list[dict[str, Any]] = []
    for line in path.read_text(encoding="utf-8", errors="ignore").splitlines():
        line = line.strip()
        if not line:
            continue
        try:
            item = json.loads(line)
        except json.JSONDecodeError:
            continue
        if isinstance(item, dict):
            rows.append(item)
    return rows


def _read_parquet(path: Path) -> list[dict[str, Any]]:
    import pyarrow.parquet as pq  # noqa: PLC0415

    return [row for row in pq.read_table(path).to_pylist() if isinstance(row, dict)]


def _read_meta(root: Path) -> dict[str, Any]:
    for name in ("meta.json", "robot_meta.json", "dataset_meta.json"):
        path = root / name
        if not path.is_file():
            continue
        try:
            data = json.loads(path.read_text(encoding="utf-8"))
        except json.JSONDecodeError:
            continue
        return data if isinstance(data, dict) else {}
    return {}


def _resolve_image(root: Path, value: Any) -> str | None:
    if value in (None, ""):
        return None
    path = Path(str(value))
    if path.is_absolute():
        return str(path)
    candidate = (root / path).resolve()
    if candidate.is_file():
        return str(candidate)
    # 兼容清单与图像位于同一目录的情况
    return str((root / path).resolve())


def _lerobot_tasks(root: Path) -> dict[int, str]:
    """LeRobot v2 tasks.jsonl -> task_index 文本。"""
    path = root / "meta" / "tasks.jsonl"
    out: dict[int, str] = {}
    if not path.is_file():
        return out
    for line in path.read_text(encoding="utf-8", errors="ignore").splitlines():
        try:
            row = json.loads(line)
        except json.JSONDecodeError:
            continue
        if not isinstance(row, dict):
            continue
        idx = row.get("task_index", row.get("index"))
        text = row.get("task", row.get("text"))
        if idx is not None and text is not None:
            try:
                out[int(idx)] = str(text)
            except (TypeError, ValueError):
                continue
    return out


def _lerobot_episode_from_name(path: Path) -> int:
    """从 episode_000123.parquet 提取 episode 索引。"""
    stem = path.stem
    digits = "".join(ch for ch in stem if ch.isdigit())
    if not digits:
        raise ValueError(f"无法从 LeRobot 文件名解析 episode: {path.name}")
    return int(digits)


def _decode_video(path: Path, out_dir: Path) -> int:
    """用 PyAV 顺序解码视频为 JPEG，返回帧数。"""
    try:
        import av  # noqa: PLC0415
    except ImportError as ex:  # pragma: no cover - 镜像缺依赖
        raise RuntimeError("LeRobot 视频解码需要 PyAV：请安装 av 或在数据集中移除视频") from ex
    out_dir.mkdir(parents=True, exist_ok=True)
    count = 0
    with av.open(str(path)) as container:
        for frame in container.decode(video=0):
            img = frame.to_image()
            img.save(out_dir / f"{count:06d}.jpg", quality=90)
            count += 1
    return count


def _collect_lerobot(root: Path, work: Path) -> tuple[list[dict[str, Any]], dict[str, Any]]:
    """解析 LeRobot v2：meta/info + data parquet + 可选 videos。"""
    info_path = root / "meta" / "info.json"
    info = json.loads(info_path.read_text(encoding="utf-8"))
    features = info.get("features") or {}
    video_keys = [k for k, v in features.items()
                  if isinstance(v, dict) and str(v.get("dtype", "")).lower() == "video"]
    tasks = _lerobot_tasks(root)
    parquets = sorted((root / "data").rglob("*.parquet"))
    if not parquets:
        raise ValueError("LeRobot v2 数据集缺少 data/**/*.parquet")
    rows: list[dict[str, Any]] = []
    for path in parquets:
        import pyarrow.parquet as pq  # noqa: PLC0415

        for raw in pq.read_table(path).to_pylist():
            if not isinstance(raw, dict):
                continue
            episode = raw.get("episode_index")
            if episode is None:
                episode = _lerobot_episode_from_name(path)
            episode = int(episode)
            frame_index = raw.get("frame_index", raw.get("index", len(rows)))
            try:
                step = int(frame_index)
            except (TypeError, ValueError):
                step = len(rows)
            state = raw.get("observation.state", raw.get("state"))
            action = raw.get("action")
            task_index = raw.get("task_index")
            language = tasks.get(int(task_index), "") if task_index is not None else ""
            rows.append({
                "id": f"lerobot-{episode}-{step}",
                "episode_id": f"episode-{episode}",
                "step": step,
                "state": _as_vector(state, "observation.state", f"{episode}-{step}"),
                "action": _as_vector(action, "action", f"{episode}-{step}"),
                "image": None,
                "video_episode": episode,
                "video_key": str(video_keys[0]) if video_keys else None,
                "video_frame": step,
                "language": language,
            })
    if not rows:
        raise ValueError("LeRobot v2 数据集没有有效时间步")
    rows.sort(key=lambda r: (r["episode_id"], r["step"], r["id"]))
    state_dim = len(rows[0]["state"])
    action_dim = len(rows[0]["action"])
    for row in rows:
        if len(row["state"]) != state_dim or len(row["action"]) != action_dim:
            raise ValueError(
                f"{row['id']}: state/action 维度不一致 "
                f"({len(row['state'])}/{len(row['action'])}, 期望 {state_dim}/{action_dim})")
    return rows, {
        "format": "lerobot-v2",
        "episodes": len({r["episode_id"] for r in rows}),
        "timesteps": len(rows),
        "stateDim": state_dim,
        "actionDim": action_dim,
        "hasImages": bool(video_keys),
        "fps": info.get("fps"),
        "videoKeys": video_keys,
        "_root": str(root),
    }


def collect(root: Path, work: Path | None = None) -> tuple[list[dict[str, Any]], dict[str, Any]]:
    """读取并规范化演示数据；返回（逐时间步记录, 元信息）。"""
    if (root / "meta" / "info.json").is_file():
        return _collect_lerobot(root, work or (root / ".robot_work"))
    meta = _read_meta(root)
    files = sorted(
        p for p in root.rglob("*")
        if p.is_file() and p.suffix.lower() in (".jsonl", ".ndjson", ".parquet")
    )
    if not files:
        raise ValueError("机器人数据集为空：需要 JSONL 或 Parquet 演示文件")

    rows: list[dict[str, Any]] = []
    for path in files:
        raw_rows = _read_parquet(path) if path.suffix.lower() == ".parquet" else _read_jsonl(path)
        for index, raw in enumerate(raw_rows):
            episode = _pick(raw, _EPISODE_KEYS)
            if episode in (None, ""):
                raise ValueError(f"{path.name}:{index + 1}: 缺少 episode_id")
            row_id = f"{episode}-{index}"
            state = _as_vector(_pick(raw, _STATE_KEYS), "state", row_id)
            action = _as_vector(_pick(raw, _ACTION_KEYS), "action", row_id)
            step_raw = _pick(raw, _STEP_KEYS)
            try:
                step = int(step_raw)
            except (TypeError, ValueError):
                step = index
            rows.append({
                "id": str(raw.get("id") or row_id),
                "episode_id": str(episode),
                "step": step,
                "state": state,
                "action": action,
                "image": _resolve_image(root, _pick(raw, _IMAGE_KEYS)),
                "language": str(_pick(raw, _LANGUAGE_KEYS) or ""),
            })

    if not rows:
        raise ValueError("机器人数据集中没有有效时间步行")
    rows.sort(key=lambda r: (r["episode_id"], r["step"], r["id"]))
    state_dim = len(rows[0]["state"])
    action_dim = len(rows[0]["action"])
    for row in rows:
        if len(row["state"]) != state_dim or len(row["action"]) != action_dim:
            raise ValueError(
                f"{row['id']}: state/action 维度不一致 "
                f"({len(row['state'])}/{len(row['action'])}, 期望 {state_dim}/{action_dim})")
    info = {
        "episodes": len({r["episode_id"] for r in rows}),
        "timesteps": len(rows),
        "stateDim": state_dim,
        "actionDim": action_dim,
        "hasImages": any(r["image"] for r in rows),
        "fps": meta.get("fps"),
        "imageSize": meta.get("image_size") or meta.get("imageSize"),
    }
    return rows, info


def _materialize_lerobot(rows: list[dict[str, Any]], root: Path,
                         work: Path) -> None:
    """仅解码被选中 episode 的视频，并回填 image 路径。"""
    by_episode: dict[int, list[dict[str, Any]]] = {}
    for row in rows:
        if row.get("video_key"):
            by_episode.setdefault(int(row["video_episode"]), []).append(row)
    frame_root = work / "lerobot_frames"
    for episode, selected in by_episode.items():
        key = str(selected[0]["video_key"])
        frames = frame_root / f"{episode:06d}"
        candidates = sorted(root.rglob(f"episode_{episode:06d}.mp4"))
        match = next((p for p in candidates if key in p.as_posix()), None)
        if match is None:
            raise FileNotFoundError(f"LeRobot episode {episode} 缺少视频 {key}: {candidates}")
        count = _decode_video(match, frames)
        for row in selected:
            idx = int(row.get("video_frame", 0))
            if idx >= count:
                raise ValueError(f"LeRobot episode {episode} 帧越界: {idx}/{count}")
            row["image"] = str(frames / f"{idx:06d}.jpg")


def _sample_episodes(rows: list[dict[str, Any]], sampling: SamplingConfig,
                     max_samples: int) -> tuple[list[dict[str, Any]], dict[str, Any]]:
    episodes = sorted({r["episode_id"] for r in rows})
    sampled, info = apply_sampling([{"episode_id": e} for e in episodes], sampling)
    selected = {item["episode_id"] for item in sampled}
    if max_samples and len(selected) > max_samples:
        selected = set(sorted(selected)[:max_samples])
    out = [r for r in rows if r["episode_id"] in selected]
    info.update({
        "totalSamples": len(rows),
        "sampledSamples": len(out),
        "episodes": len(episodes),
        "sampledEpisodes": len(selected),
        "sampleRatio": round(len(selected) / len(episodes), 6) if episodes else 0.0,
        "maxSamplesCap": max_samples or None,
    })
    return out, info


class RobotDatasetLoader:
    """机器人演示加载器（name="robot"）。"""

    name = "robot"

    def _records(self, uri: str, storage: Any, work: Path) -> tuple[list[dict[str, Any]], dict[str, Any]]:
        if uri.startswith("s3://"):
            bucket, prefix = MinioStorage.parse_uri(uri)
            dest = work / "dataset"
            names = storage.download_prefix(bucket, prefix, dest)
            logger.info("[TRAINER ROBOT] downloaded dataset objects=%d", len(names))
            return collect(dest, work)
        return collect(Path(uri), work)

    def load(self, *, uri: str, storage: Any, work: Path, sampling: SamplingConfig,
             max_samples: int, stream_threshold: int) -> tuple[list[str], dict[str, Any]]:
        records, info = self.load_records(
            uri=uri, storage=storage, work=work, sampling=sampling,
            max_samples=max_samples, stream_threshold=stream_threshold)
        return [r["id"] for r in records], info

    def load_records(self, *, uri: str, storage: Any, work: Path, sampling: SamplingConfig,
                     max_samples: int, stream_threshold: int) -> tuple[list[dict[str, Any]], dict[str, Any]]:
        rows, info = self._records(uri, storage, work)
        root = Path(info.pop("_root", str(work)))
        sampled, sample_info = _sample_episodes(rows, sampling, max_samples)
        if info.get("videoKeys"):
            _materialize_lerobot(sampled, root, work)
            info["hasImages"] = any(r.get("image") for r in sampled)
        info.update(sample_info)
        return sampled, info

    def load_rows(self, *, uri: str, storage: Any, work: Path) -> list[dict[str, Any]]:
        rows, info = self._records(uri, storage, work)
        if info.get("videoKeys"):
            _materialize_lerobot(rows, Path(info.get("_root", str(work))), work)
        return rows


register(DATASET_LOADER, "robot")(RobotDatasetLoader())
