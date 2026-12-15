# AI-MaaS - AI Model as a Service Platform
# Copyright (c) 2026 清如许 <solomonxu@163.com>
# SPDX-License-Identifier: Apache-2.0

"""机器人策略公共工具：episode 切分、归一化、chunk 构造与图像张量。"""

from __future__ import annotations

import random
from typing import Any


def as_bool(value: Any, default: bool) -> bool:
    """宽松布尔解析（兼容 YAML/JSON 字符串）。"""
    if value is None:
        return default
    if isinstance(value, str):
        return value.strip().lower() in ("1", "true", "yes", "on")
    return bool(value)


def split_episodes(records: list[dict[str, Any]], eval_ratio: float,
                   seed: int) -> tuple[list[dict[str, Any]], list[dict[str, Any]]]:
    """按 episode 划分训练/验证，禁止同一演示跨集合。"""
    episodes = sorted({str(r["episode_id"]) for r in records})
    rng = random.Random(seed)
    rng.shuffle(episodes)
    val_count = 0
    if len(episodes) >= 2 and eval_ratio > 0:
        val_count = min(len(episodes) - 1, max(1, int(round(len(episodes) * eval_ratio))))
    val_ids = set(episodes[:val_count])
    train = [r for r in records if str(r["episode_id"]) not in val_ids]
    val = [r for r in records if str(r["episode_id"]) in val_ids]
    return train or records, val


def compute_norm(records: list[dict[str, Any]]) -> dict[str, list[float]]:
    """计算 state/action 均值与标准差（仅训练集）。"""
    import numpy as np  # noqa: PLC0415

    states = np.asarray([r["state"] for r in records], dtype="float32")
    actions = np.asarray([r["action"] for r in records], dtype="float32")
    return {
        "stateMean": states.mean(axis=0).tolist(),
        "stateStd": np.maximum(states.std(axis=0), 1e-6).tolist(),
        "actionMean": actions.mean(axis=0).tolist(),
        "actionStd": np.maximum(actions.std(axis=0), 1e-6).tolist(),
    }


def regression_metrics(pred: list[list[float]], target: list[list[float]]) -> dict[str, float]:
    """动作 MAE / MSE（原始单位）。"""
    import numpy as np  # noqa: PLC0415

    if not pred or not target:
        return {"actionMAE": 0.0, "actionMSE": 0.0}
    p = np.asarray(pred, dtype="float64")
    t = np.asarray(target, dtype="float64")
    diff = p - t
    return {
        "actionMAE": round(float(np.abs(diff).mean()), 6),
        "actionMSE": round(float((diff ** 2).mean()), 6),
    }


def chunk_targets(records: list[dict[str, Any]], horizon: int) -> list[dict[str, Any]]:
    """为每个时间步构造未来 H 步动作与有效 mask（episode 末尾 padding）。"""
    horizon = max(1, int(horizon))
    by_episode: dict[str, list[int]] = {}
    for idx, row in enumerate(records):
        by_episode.setdefault(str(row["episode_id"]), []).append(idx)
    chunks: list[dict[str, Any]] = []
    for indices in by_episode.values():
        indices.sort(key=lambda i: (records[i].get("step", i), records[i]["id"]))
        positions = {idx: pos for pos, idx in enumerate(indices)}
        for idx in indices:
            pos = positions[idx]
            target = []
            mask = []
            for offset in range(horizon):
                j = pos + offset
                if j < len(indices):
                    target.append(records[indices[j]]["action"])
                    mask.append(1.0)
                else:
                    target.append([0.0] * len(records[idx]["action"]))
                    mask.append(0.0)
            chunks.append({"index": idx, "target": target, "mask": mask})
    chunks.sort(key=lambda item: item["index"])
    return chunks


def image_tensor(torch: Any, np: Any, path: str | None, size: int) -> Any:
    """读取单张图像为 [3,H,W] float 张量。"""
    if not path:
        raise ValueError("启用了图像输入，但样本缺少 image 路径")
    try:
        from PIL import Image  # noqa: PLC0415
    except ImportError as ex:  # pragma: no cover - 依赖缺失
        raise RuntimeError("图像训练需要 Pillow：请安装 pillow 或设置 use_images=false") from ex
    with Image.open(path) as img:
        arr = np.asarray(img.convert("RGB").resize((size, size)), dtype="float32") / 255.0
    return torch.from_numpy(arr).permute(2, 0, 1)


def load_image_cache(np: Any, rows: list[dict[str, Any]], size: int) -> Any:
    """将图像预加载为 uint8 数组 [N,3,H,W]，避免每 epoch 重复解码。"""
    from PIL import Image  # noqa: PLC0415

    out = np.empty((len(rows), 3, size, size), dtype="uint8")
    for idx, row in enumerate(rows):
        path = row.get("image")
        if not path:
            raise ValueError("启用了图像输入，但样本缺少 image 路径")
        with Image.open(path) as img:
            arr = np.asarray(img.convert("RGB").resize((size, size)), dtype="uint8")
        out[idx] = arr.transpose(2, 0, 1)
    return out


def build_condition_encoder(torch: Any, state_dim: int, hidden: int,
                            use_images: bool, image_backbone: str = "cnn",
                            pretrained_image: bool = False) -> Any:
    """构造 state + 可选图像的条件编码器（ACT/DP 共用）。"""
    nn = torch.nn

    class Encoder(nn.Module):
        def __init__(self) -> None:
            super().__init__()
            self.use_images = use_images
            self.state = nn.Sequential(
                nn.Linear(state_dim, hidden), nn.ReLU(),
                nn.Linear(hidden, hidden), nn.ReLU())
            if use_images:
                if image_backbone == "resnet18":
                    try:
                        from torchvision import models  # noqa: PLC0415
                    except ImportError as ex:  # pragma: no cover
                        raise RuntimeError("image_backbone=resnet18 需要 torchvision") from ex
                    weights = models.ResNet18_Weights.DEFAULT if pretrained_image else None
                    net = models.resnet18(weights=weights)
                    self.image = nn.Sequential(
                        *list(net.children())[:-1], nn.Flatten(),
                        nn.Linear(512, hidden), nn.ReLU())
                else:
                    self.image = nn.Sequential(
                        nn.Conv2d(3, 32, 5, stride=2, padding=2), nn.ReLU(),
                        nn.Conv2d(32, 64, 3, stride=2, padding=1), nn.ReLU(),
                        nn.Conv2d(64, 128, 3, stride=2, padding=1), nn.ReLU(),
                        nn.AdaptiveAvgPool2d(1), nn.Flatten(),
                        nn.Linear(128, hidden), nn.ReLU())
                self.fuse = nn.Sequential(nn.Linear(hidden * 2, hidden), nn.ReLU())
            else:
                self.image = None
                self.fuse = nn.Identity()

        def forward(self, state: Any, image: Any = None) -> Any:
            feat = self.state(state)
            if self.use_images:
                if image is None:
                    raise ValueError("策略启用了图像输入，但 batch 缺少 image")
                feat = self.fuse(torch.cat([feat, self.image(image)], dim=1))
            return feat

    return Encoder()
