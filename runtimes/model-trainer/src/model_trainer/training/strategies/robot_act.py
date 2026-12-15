# AI-MaaS - AI Model as a Service Platform
# Copyright (c) 2026 清如许 <solomonxu@163.com>
# SPDX-License-Identifier: Apache-2.0

"""机器人 ACT-lite（Action Chunking Transformer）。

- 观测：state + 可选图像；
- 目标：未来 H 步动作序列（episode 末尾 padding，mask 后不计 loss）；
- 结构：条件编码器 + Transformer Encoder/Decoder + H 个动作 query；
- 指标：firstActionMAE / chunkActionMAE / chunkActionMSE。
"""

from __future__ import annotations

import json
import random
from pathlib import Path
from typing import Any

from model_trainer.config.registry import STRATEGY, register
from model_trainer.training.contracts import TrainContext
from model_trainer.training.control import TrainControl
from model_trainer.training.strategies.hf_peft import HfPeftStrategy
from model_trainer.training.strategies.robot_common import (
    as_bool,
    build_condition_encoder,
    chunk_targets,
    compute_norm,
    load_image_cache,
    regression_metrics,
    split_episodes,
)
from model_trainer.training.types import TrainArtifact

_hfp = HfPeftStrategy()


def build_act(torch: Any, state_dim: int, action_dim: int, hidden: int,
              chunk_size: int, n_heads: int, n_layers: int, use_images: bool,
              dropout: float = 0.1, image_backbone: str = "cnn",
              pretrained_image: bool = False) -> Any:
    """构造 ACT-lite 策略。"""
    nn = torch.nn
    encoder = build_condition_encoder(torch, state_dim, hidden, use_images,
                                       image_backbone, pretrained_image)

    class ACTPolicy(nn.Module):
        def __init__(self) -> None:
            super().__init__()
            self.condition = encoder
            layer = nn.TransformerEncoderLayer(
                d_model=hidden, nhead=n_heads, dim_feedforward=hidden * 2,
                dropout=dropout, batch_first=True)
            self.encoder = nn.TransformerEncoder(layer, num_layers=n_layers)
            decoder_layer = nn.TransformerDecoderLayer(
                d_model=hidden, nhead=n_heads, dim_feedforward=hidden * 2,
                dropout=dropout, batch_first=True)
            self.decoder = nn.TransformerDecoder(decoder_layer, num_layers=n_layers)
            self.query = nn.Parameter(torch.randn(1, chunk_size, hidden) * 0.02)
            self.head = nn.Linear(hidden, action_dim)

        def forward(self, state: Any, image: Any = None) -> Any:
            cond = self.condition(state, image)
            memory = self.encoder(cond.unsqueeze(1))
            queries = self.query.expand(state.shape[0], -1, -1)
            return self.head(self.decoder(queries, memory))

    return ACTPolicy()


class RobotACTStrategy:
    """机器人 ACT-lite（name="robot-act"）。"""

    name = "robot-act"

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
        hidden = max(8, int(hyper.get("hidden_size", 128) or 128))
        n_heads = max(1, int(hyper.get("n_heads", 4) or 4))
        if hidden % n_heads:
            hidden = n_heads * max(1, hidden // n_heads)
        n_layers = max(1, int(hyper.get("n_layers", 2) or 2))
        chunk_size = max(1, int(hyper.get("chunk_size", 16) or 16))
        dropout = float(hyper.get("dropout", 0.1) or 0.1)
        eval_ratio = float(hyper.get("eval_ratio", 0.1) or 0.1)
        seed = int(hyper.get("seed", 42) or 42)
        has_images = any(r.get("image") for r in records)
        use_images = as_bool(hyper.get("use_images"), has_images)
        if use_images and not has_images:
            raise ValueError("use_images=true，但数据集中没有 image 字段")
        image_size = int(ctx.config.image_size or hyper.get("image_size") or 96)
        image_backbone = str(hyper.get("image_backbone") or "resnet18" if use_images else "cnn")
        pretrained_image = as_bool(hyper.get("pretrained_image"), True)
        train_rows, val_rows = split_episodes(records, eval_ratio, seed)
        norm = compute_norm(train_rows)
        train_chunks = chunk_targets(train_rows, chunk_size)
        val_chunks = chunk_targets(val_rows, chunk_size) if val_rows else []
        train_images = load_image_cache(np, train_rows, image_size) if use_images else None
        val_images = load_image_cache(np, val_rows, image_size) if use_images and val_rows else None
        ctx.log(
            f"[ROBOT ACT] start samples={len(records)} episodes={len({r['episode_id'] for r in records})} "
            f"stateDim={state_dim} actionDim={action_dim} chunk={chunk_size} images={use_images}")

        _hfp._report(ctx, "train", 15)
        model = build_act(torch, state_dim, action_dim, hidden, chunk_size, n_heads,
                          n_layers, use_images, dropout, image_backbone,
                          pretrained_image).to(device)
        if getattr(ctx, "resume_dir", None):
            self._restore(torch, model, Path(ctx.resume_dir), device)
            ctx.log(f"检查点已恢复 model={ctx.resume_dir}")
        opt = torch.optim.AdamW(
            model.parameters(), lr=float(ctx.config.lr),
            weight_decay=float(hyper.get("weight_decay", 1e-4) or 1e-4))
        ctl = TrainControl.from_ctx(ctx, log=ctx.log)
        payload_args = (norm, state_dim, action_dim, hidden, chunk_size, n_heads,
                        n_layers, use_images, image_size, dropout, image_backbone,
                        pretrained_image)
        writer = self._checkpoint_writer(torch, model, *payload_args)
        baseline = self._eval(torch, np, model, val_rows, val_chunks, norm, device,
                              image_size, use_images, val_images) if val_chunks else {}
        train_loss = self._loop(ctx, torch, np, model, opt, train_rows, train_chunks, norm,
                                device, image_size, use_images, ctl, writer, chunk_size,
                                train_images)
        _hfp._report(ctx, "save", 85)
        metrics = {
            "samples": len(records),
            "trainSamples": len(train_rows),
            "evalSamples": len(val_rows),
            "episodes": len({r["episode_id"] for r in records}),
            "stateDim": state_dim,
            "actionDim": action_dim,
            "chunkSize": chunk_size,
            "useImages": use_images,
            "imageBackbone": image_backbone if use_images else None,
            "pretrainedImage": pretrained_image if use_images else False,
            "trainLoss": round(train_loss, 6),
        }
        metrics.update({f"baseline{k[0].upper() + k[1:]}": v for k, v in baseline.items()})
        if val_chunks:
            metrics.update(self._eval(torch, np, model, val_rows, val_chunks, norm, device,
                                      image_size, use_images, val_images))
        if not ctx.main_process:
            _hfp._report(ctx, "cleanup", 99)
            return TrainArtifact(uri="", checksum="", size_bytes=0, files=[], metrics={})
        artifact = self._save(ctx, torch, model, metrics, *payload_args)
        ctx.log(f"[ROBOT ACT] done metrics={metrics}")
        return artifact

    def _batch(self, torch: Any, np: Any, rows: list[dict[str, Any]],
               chunks: list[dict[str, Any]], indices: list[int],
               norm: dict[str, list[float]], image_size: int, use_images: bool,
               device: str, image_cache: Any = None) -> tuple[Any, Any, Any, Any]:
        state_mean = torch.tensor(norm["stateMean"], dtype=torch.float32)
        state_std = torch.tensor(norm["stateStd"], dtype=torch.float32)
        action_mean = torch.tensor(norm["actionMean"], dtype=torch.float32)
        action_std = torch.tensor(norm["actionStd"], dtype=torch.float32)
        states = torch.tensor([rows[chunks[i]["index"]]["state"] for i in indices], dtype=torch.float32)
        targets = torch.tensor([chunks[i]["target"] for i in indices], dtype=torch.float32)
        masks = torch.tensor([chunks[i]["mask"] for i in indices], dtype=torch.float32)
        states = (states - state_mean) / state_std
        targets = (targets - action_mean) / action_std
        images = None
        if use_images:
            if image_cache is None:
                raise ValueError("启用图像输入但缺少图像缓存")
            images = torch.from_numpy(image_cache[indices].copy()).float() / 255.0
        return (states.to(device), targets.to(device), masks.to(device),
                images.to(device) if images is not None else None)

    def _loop(self, ctx: TrainContext, torch: Any, np: Any, model: Any, opt: Any,
              rows: list[dict[str, Any]], chunks: list[dict[str, Any]],
              norm: dict[str, list[float]], device: str, image_size: int,
              use_images: bool, ctl: TrainControl, writer: Any, chunk_size: int,
              image_cache: Any = None) -> float:
        epochs = max(1, int(ctx.config.epochs))
        batch = max(1, int(ctx.config.per_device_batch_size))
        total_steps = max(1, (len(chunks) + batch - 1) // batch * epochs)
        step = 0
        last = 0.0
        stop = False
        rng = random.Random(int((getattr(ctx.spec, "hyperparams", None) or {}).get("seed", 42)))
        for epoch in range(epochs):
            model.train()
            order = list(range(len(chunks)))
            rng.shuffle(order)
            losses: list[float] = []
            for start in range(0, len(order), batch):
                indices = order[start:start + batch]
                states, targets, masks, images = self._batch(
                    torch, np, rows, chunks, indices, norm, image_size, use_images,
                    device, image_cache)
                pred = model(states, images)
                raw = torch.nn.functional.smooth_l1_loss(pred, targets, reduction="none")
                loss = (raw.mean(dim=2) * masks).sum() / masks.sum().clamp_min(1)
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
              chunks: list[dict[str, Any]], norm: dict[str, list[float]], device: str,
              image_size: int, use_images: bool, image_cache: Any = None) -> dict[str, float]:
        model.eval()
        action_mean = np.asarray(norm["actionMean"], dtype="float64")
        action_std = np.asarray(norm["actionStd"], dtype="float64")
        preds: list[list[float]] = []
        targets: list[list[float]] = []
        first_pred: list[list[float]] = []
        first_target: list[list[float]] = []
        batch = 32
        with torch.no_grad():
            for start in range(0, len(chunks), batch):
                indices = list(range(start, min(start + batch, len(chunks))))
                states, _, masks, images = self._batch(
                    torch, np, rows, chunks, indices, norm, image_size, use_images,
                    device, image_cache)
                pred = model(states, images).detach().cpu().numpy().astype("float64")
                pred = pred * action_std + action_mean
                for local, idx in enumerate(indices):
                    chunk = chunks[idx]
                    for h, valid in enumerate(chunk["mask"]):
                        if not valid:
                            continue
                        preds.append(pred[local, h].tolist())
                        targets.append(chunk["target"][h])
                        if h == 0:
                            first_pred.append(pred[local, h].tolist())
                            first_target.append(chunk["target"][h])
        metrics = regression_metrics(preds, targets)
        metrics["chunkActionMAE"] = metrics.pop("actionMAE")
        metrics["chunkActionMSE"] = metrics.pop("actionMSE")
        metrics.update({f"first{k[0].upper() + k[1:]}": v
                        for k, v in regression_metrics(first_pred, first_target).items()})
        return metrics

    def _payload(self, torch: Any, model: Any, norm: dict[str, list[float]],
                 state_dim: int, action_dim: int, hidden: int, chunk_size: int,
                 n_heads: int, n_layers: int, use_images: bool, image_size: int,
                 dropout: float, image_backbone: str = "cnn",
                 pretrained_image: bool = False) -> dict[str, Any]:
        return {
            "state_dict": model.state_dict(),
            "config": {
                "modelType": "act", "stateDim": state_dim, "actionDim": action_dim,
                "hiddenSize": hidden, "chunkSize": chunk_size, "nHeads": n_heads,
                "nLayers": n_layers, "useImages": use_images, "imageSize": image_size,
                "dropout": dropout, "imageBackbone": image_backbone,
                "pretrainedImage": pretrained_image,
            },
            "norm": norm,
        }

    def _checkpoint_writer(self, torch: Any, model: Any, norm: dict[str, list[float]],
                           state_dim: int, action_dim: int, hidden: int, chunk_size: int,
                           n_heads: int, n_layers: int, use_images: bool, image_size: int,
                           dropout: float, image_backbone: str = "cnn",
                           pretrained_image: bool = False) -> Any:
        def writer(ckpt_dir: Path) -> None:
            torch.save(self._payload(torch, model, norm, state_dim, action_dim, hidden,
                                     chunk_size, n_heads, n_layers, use_images,
                                     image_size, dropout, image_backbone,
                                     pretrained_image), str(ckpt_dir / "policy.pt"))
        return writer

    def _restore(self, torch: Any, model: Any, ckpt_dir: Path, device: str) -> None:
        path = ckpt_dir / "policy.pt"
        if not path.is_file():
            raise ValueError(f"ACT 检查点缺少 policy.pt: {ckpt_dir}")
        payload = torch.load(path, map_location=device, weights_only=False)
        model.load_state_dict(payload.get("state_dict", payload))

    def _save(self, ctx: TrainContext, torch: Any, model: Any, metrics: dict[str, Any],
              norm: dict[str, list[float]], state_dim: int, action_dim: int, hidden: int,
              chunk_size: int, n_heads: int, n_layers: int, use_images: bool,
              image_size: int, dropout: float, image_backbone: str = "cnn",
              pretrained_image: bool = False) -> TrainArtifact:
        out_dir = ctx.work / "adapter"
        out_dir.mkdir(parents=True, exist_ok=True)
        payload = self._payload(torch, model, norm, state_dim, action_dim, hidden,
                                chunk_size, n_heads, n_layers, use_images, image_size,
                                dropout, image_backbone, pretrained_image)
        torch.save(payload, str(out_dir / "policy.pt"))
        meta = {"strategy": self.name, "task": "robot-act", "modality": "robot",
                "chunkSize": chunk_size, "norm": norm, **payload["config"]}
        (out_dir / "robot_meta.json").write_text(
            json.dumps(meta, ensure_ascii=False, indent=2), encoding="utf-8")
        (out_dir / "train_meta.json").write_text(
            json.dumps({"strategy": self.name, **metrics}, ensure_ascii=False, indent=2),
            encoding="utf-8")
        files = sorted(p.relative_to(out_dir).as_posix() for p in out_dir.rglob("*") if p.is_file())
        _hfp._report(ctx, "upload", 92)
        artifact = _hfp._upload(ctx, out_dir, files)
        artifact.metrics.update({"modality": "robot", "task": "robot-act", **metrics})
        return artifact


register(STRATEGY, "robot-act")(RobotACTStrategy())
