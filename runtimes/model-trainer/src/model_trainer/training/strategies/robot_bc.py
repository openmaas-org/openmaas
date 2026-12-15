# AI-MaaS - AI Model as a Service Platform
# Copyright (c) 2026 清如许 <solomonxu@163.com>
# SPDX-License-Identifier: Apache-2.0

"""机器人行为克隆（Behavior Cloning MVP，模态 ``robot``）。

- 数据：逐时间步 ``state`` / ``action``，可选 ``image``；按 episode 切分训练/验证；
- 模型：state MLP + 可选轻量 CNN 图像编码 → 动作回归头；
- 指标：动作 MAE / MSE（原始动作单位）；
- 产物：``policy.pt``（state_dict + config + normalization）、``robot_meta.json``。
"""

from __future__ import annotations

import json
import logging
import random
from pathlib import Path
from typing import Any

from model_trainer.config.registry import STRATEGY, register
from model_trainer.training.contracts import TrainContext
from model_trainer.training.control import TrainControl
from model_trainer.training.strategies.hf_peft import HfPeftStrategy
from model_trainer.training.types import TrainArtifact

logger = logging.getLogger(__name__)
_hfp = HfPeftStrategy()


def _as_bool(value: Any, default: bool) -> bool:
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


def build_policy(torch: Any, state_dim: int, action_dim: int, hidden: int,
                 use_images: bool, dropout: float = 0.1) -> Any:
    """构造 state + 可选图像的 BC 策略网络。"""
    nn = torch.nn

    class Policy(nn.Module):
        def __init__(self) -> None:
            super().__init__()
            self.use_images = use_images
            self.state_encoder = nn.Sequential(
                nn.Linear(state_dim, hidden), nn.ReLU(),
                nn.Linear(hidden, hidden), nn.ReLU())
            if use_images:
                self.image_encoder = nn.Sequential(
                    nn.Conv2d(3, 32, 5, stride=2, padding=2), nn.ReLU(),
                    nn.Conv2d(32, 64, 3, stride=2, padding=1), nn.ReLU(),
                    nn.Conv2d(64, 128, 3, stride=2, padding=1), nn.ReLU(),
                    nn.AdaptiveAvgPool2d(1), nn.Flatten(),
                    nn.Linear(128, hidden), nn.ReLU())
            self.head = nn.Sequential(
                nn.Linear(hidden * (2 if use_images else 1), hidden), nn.ReLU(),
                nn.Dropout(dropout), nn.Linear(hidden, action_dim))

        def forward(self, state: Any, image: Any = None) -> Any:
            feat = self.state_encoder(state)
            if self.use_images:
                if image is None:
                    raise ValueError("策略启用了图像输入，但 batch 缺少 image")
                feat = torch.cat([feat, self.image_encoder(image)], dim=1)
            return self.head(feat)

    return Policy()


class RobotBCStrategy:
    """机器人行为克隆（name="robot-bc"）。"""

    name = "robot-bc"

    def train(self, ctx: TrainContext) -> TrainArtifact:
        import numpy as np  # noqa: PLC0415
        import torch  # noqa: PLC0415

        hyper = dict(getattr(ctx.spec, "hyperparams", None) or {})
        records = [r for r in ctx.records if r.get("state") and r.get("action")]
        if not records:
            raise ValueError("机器人数据为空：需要 state/action 时间步")
        device = ctx.config.device
        state_dim = len(records[0]["state"])
        action_dim = len(records[0]["action"])
        hidden = max(8, int(hyper.get("hidden_size", 256) or 256))
        dropout = float(hyper.get("dropout", 0.1) or 0.1)
        eval_ratio = float(hyper.get("eval_ratio", 0.1) or 0.1)
        seed = int(hyper.get("seed", 42) or 42)
        has_images = any(r.get("image") for r in records)
        use_images = _as_bool(hyper.get("use_images"), has_images)
        if use_images and not has_images:
            raise ValueError("use_images=true，但数据集中没有 image 字段")
        image_size = int(ctx.config.image_size or hyper.get("image_size") or 96)
        train_rows, val_rows = split_episodes(records, eval_ratio, seed)
        norm = compute_norm(train_rows)
        ctx.log(
            f"[ROBOT] start samples={len(records)} episodes={len({r['episode_id'] for r in records})} "
            f"stateDim={state_dim} actionDim={action_dim} images={use_images} imageSize={image_size}")

        _hfp._report(ctx, "train", 15)
        model = build_policy(torch, state_dim, action_dim, hidden, use_images, dropout).to(device)
        if getattr(ctx, "resume_dir", None):
            self._restore(torch, model, Path(ctx.resume_dir), device)
            ctx.log(f"检查点已恢复 model={ctx.resume_dir}")
        opt = torch.optim.AdamW(
            model.parameters(), lr=float(ctx.config.lr),
            weight_decay=float(hyper.get("weight_decay", 1e-4) or 1e-4))
        ctl = TrainControl.from_ctx(ctx, log=ctx.log)
        writer = self._checkpoint_writer(torch, model, norm, state_dim, action_dim,
                                         hidden, use_images, image_size)
        train_loss = self._loop(
            ctx, torch, np, model, opt, train_rows, norm, device, train_rows,
            image_size, use_images, ctl, writer)
        _hfp._report(ctx, "save", 85)
        metrics = {
            "samples": len(records),
            "trainSamples": len(train_rows),
            "evalSamples": len(val_rows),
            "episodes": len({r["episode_id"] for r in records}),
            "stateDim": state_dim,
            "actionDim": action_dim,
            "useImages": use_images,
            "trainLoss": round(train_loss, 6),
        }
        if val_rows:
            metrics.update(self._eval(torch, np, model, val_rows, norm, device,
                                      image_size, use_images))
        if not ctx.main_process:
            _hfp._report(ctx, "cleanup", 99)
            return TrainArtifact(uri="", checksum="", size_bytes=0, files=[], metrics={})
        artifact = self._save(ctx, torch, model, norm, metrics, state_dim, action_dim,
                              hidden, use_images, image_size, dropout)
        ctx.log(f"[ROBOT] done metrics={metrics}")
        return artifact

    # ---- 张量/图像 ----
    def _batch(self, torch: Any, np: Any, rows: list[dict[str, Any]],
               indices: list[int], norm: dict[str, list[float]], image_size: int,
               use_images: bool, device: str) -> tuple[Any, Any, Any]:
        state_mean = torch.tensor(norm["stateMean"], dtype=torch.float32)
        state_std = torch.tensor(norm["stateStd"], dtype=torch.float32)
        action_mean = torch.tensor(norm["actionMean"], dtype=torch.float32)
        action_std = torch.tensor(norm["actionStd"], dtype=torch.float32)
        states = torch.tensor([rows[i]["state"] for i in indices], dtype=torch.float32)
        actions = torch.tensor([rows[i]["action"] for i in indices], dtype=torch.float32)
        states = (states - state_mean) / state_std
        actions = (actions - action_mean) / action_std
        images = None
        if use_images:
            images = torch.stack([self._image(torch, np, rows[i]["image"], image_size)
                                  for i in indices])
        return states.to(device), actions.to(device), images.to(device) if images is not None else None

    def _image(self, torch: Any, np: Any, path: str | None, size: int) -> Any:
        if not path:
            raise ValueError("启用了图像输入，但样本缺少 image 路径")
        try:
            from PIL import Image  # noqa: PLC0415
        except ImportError as ex:  # pragma: no cover - 依赖缺失
            raise RuntimeError("图像训练需要 Pillow：请安装 pillow 或设置 use_images=false") from ex
        with Image.open(path) as img:
            arr = np.asarray(img.convert("RGB").resize((size, size)), dtype="float32") / 255.0
        return torch.from_numpy(arr).permute(2, 0, 1)

    # ---- 训练/评估 ----
    def _loop(self, ctx: TrainContext, torch: Any, np: Any, model: Any, opt: Any,
              rows: list[dict[str, Any]], norm: dict[str, list[float]], device: str,
              train_rows: list[dict[str, Any]], image_size: int, use_images: bool,
              ctl: TrainControl, writer: Any) -> float:
        epochs = max(1, int(ctx.config.epochs))
        batch = max(1, int(ctx.config.per_device_batch_size))
        total_steps = max(1, (len(rows) + batch - 1) // batch * epochs)
        step = 0
        last = 0.0
        stop = False
        rng = random.Random(int((getattr(ctx.spec, "hyperparams", None) or {}).get("seed", 42)))
        for epoch in range(epochs):
            model.train()
            order = list(range(len(train_rows)))
            rng.shuffle(order)
            losses: list[float] = []
            for start in range(0, len(order), batch):
                indices = order[start:start + batch]
                states, actions, images = self._batch(
                    torch, np, train_rows, indices, norm, image_size, use_images, device)
                pred = model(states, images)
                loss = torch.nn.functional.smooth_l1_loss(pred, actions)
                opt.zero_grad(set_to_none=True)
                loss.backward()
                opt.step()
                losses.append(float(loss.detach().cpu()))
                step += 1
                directives = ctl.tick(step=step, epoch=epoch + 1, optimizer=opt)
                if directives.save:
                    ctl.save(writer, step=step, epoch=epoch + 1, reason=directives.reason)
                if directives.stop:
                    stop = True
                    break
                if step % 10 == 0 or step == total_steps:
                    pct = min(80, int(15 + 65 * step / total_steps))
                    _hfp._report(ctx, "train", pct, step, total_steps,
                                 {"loss": round(sum(losses) / len(losses), 6)})
            last = sum(losses) / len(losses) if losses else last
            if stop:
                break
        return last

    def _eval(self, torch: Any, np: Any, model: Any, rows: list[dict[str, Any]],
              norm: dict[str, list[float]], device: str, image_size: int,
              use_images: bool) -> dict[str, float]:
        model.eval()
        pred_raw: list[list[float]] = []
        target_raw: list[list[float]] = []
        action_mean = np.asarray(norm["actionMean"], dtype="float64")
        action_std = np.asarray(norm["actionStd"], dtype="float64")
        batch = 32
        with torch.no_grad():
            for start in range(0, len(rows), batch):
                indices = list(range(start, min(start + batch, len(rows))))
                states, _, images = self._batch(
                    torch, np, rows, indices, norm, image_size, use_images, device)
                pred = model(states, images).detach().cpu().numpy().astype("float64")
                pred_raw.extend((pred * action_std + action_mean).tolist())
                target_raw.extend([rows[i]["action"] for i in indices])
        return regression_metrics(pred_raw, target_raw)

    # ---- 检查点/产物 ----
    def _payload(self, torch: Any, model: Any, norm: dict[str, list[float]],
                 state_dim: int, action_dim: int, hidden: int, use_images: bool,
                 image_size: int) -> dict[str, Any]:
        return {
            "state_dict": model.state_dict(),
            "config": {
                "stateDim": state_dim, "actionDim": action_dim, "hiddenSize": hidden,
                "useImages": use_images, "imageSize": image_size,
            },
            "norm": norm,
        }

    def _checkpoint_writer(self, torch: Any, model: Any, norm: dict[str, list[float]],
                           state_dim: int, action_dim: int, hidden: int,
                           use_images: bool, image_size: int) -> Any:
        def writer(ckpt_dir: Path) -> None:
            payload = self._payload(torch, model, norm, state_dim, action_dim,
                                    hidden, use_images, image_size)
            torch.save(payload, str(ckpt_dir / "policy.pt"))
        return writer

    def _restore(self, torch: Any, model: Any, ckpt_dir: Path, device: str) -> None:
        path = ckpt_dir / "policy.pt"
        if not path.is_file():
            raise ValueError(f"机器人检查点缺少 policy.pt: {ckpt_dir}")
        payload = torch.load(path, map_location=device, weights_only=False)
        state = payload.get("state_dict", payload) if isinstance(payload, dict) else payload
        model.load_state_dict(state)

    def _save(self, ctx: TrainContext, torch: Any, model: Any, norm: dict[str, list[float]],
              metrics: dict[str, Any], state_dim: int, action_dim: int, hidden: int,
              use_images: bool, image_size: int, dropout: float) -> TrainArtifact:
        out_dir = ctx.work / "adapter"
        out_dir.mkdir(parents=True, exist_ok=True)
        payload = self._payload(torch, model, norm, state_dim, action_dim,
                                hidden, use_images, image_size)
        torch.save(payload, str(out_dir / "policy.pt"))
        meta = {
            "strategy": self.name, "task": "robot-bc", "modality": "robot",
            "stateDim": state_dim, "actionDim": action_dim, "hiddenSize": hidden,
            "dropout": dropout, "useImages": use_images, "imageSize": image_size,
            "norm": norm,
        }
        (out_dir / "robot_meta.json").write_text(
            json.dumps(meta, ensure_ascii=False, indent=2), encoding="utf-8")
        (out_dir / "train_meta.json").write_text(
            json.dumps({"strategy": self.name, **metrics}, ensure_ascii=False, indent=2),
            encoding="utf-8")
        files = sorted(p.relative_to(out_dir).as_posix() for p in out_dir.rglob("*") if p.is_file())
        _hfp._report(ctx, "upload", 92)
        artifact = _hfp._upload(ctx, out_dir, files)
        artifact.metrics.update({"modality": "robot", "task": "robot-bc", **metrics})
        return artifact


register(STRATEGY, "robot-bc")(RobotBCStrategy())
