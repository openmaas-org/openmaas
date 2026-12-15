# AI-MaaS - AI Model as a Service Platform
# Copyright (c) 2026 清如许 <solomonxu@163.com>
# SPDX-License-Identifier: Apache-2.0

"""机器人 Diffusion Policy-lite（动作序列扩散）。

- 条件：state + 可选图像；
- 动作：未来 H 步动作序列；
- 去噪：小型 1D 卷积网络 + FiLM 条件 + 正弦时间步；
- 训练：DDPM noise prediction；
- 评估：DDIM 风格采样后计算动作 MAE/MSE。
"""

from __future__ import annotations

import json
import math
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
    image_tensor,
    regression_metrics,
    split_episodes,
)
from model_trainer.training.types import TrainArtifact

_hfp = HfPeftStrategy()


def _betas(torch: Any, steps: int, device: str) -> tuple[Any, Any, Any]:
    """线性 beta schedule：返回 beta/alphas_cumprod/device。"""
    beta = torch.linspace(1e-4, 0.02, steps, device=device)
    alpha = 1.0 - beta
    abar = torch.cumprod(alpha, dim=0)
    return beta, alpha, abar


def build_diffusion_policy(torch: Any, state_dim: int, action_dim: int, hidden: int,
                           horizon: int, use_images: bool, dropout: float = 0.1) -> Any:
    """构造 1D 卷积 Diffusion Policy-lite。"""
    nn = torch.nn
    cond_encoder = build_condition_encoder(torch, state_dim, hidden, use_images)

    class Sinusoidal(nn.Module):
        def __init__(self, dim: int) -> None:
            super().__init__()
            self.dim = dim

        def forward(self, t: Any) -> Any:
            half = self.dim // 2
            freqs = torch.exp(-math.log(10000.0) * torch.arange(half, device=t.device) / half)
            args = t.float()[:, None] * freqs[None, :]
            emb = torch.cat([torch.sin(args), torch.cos(args)], dim=1)
            return emb if self.dim % 2 == 0 else torch.cat([emb, torch.zeros_like(t[:, None])], dim=1)

    class Block(nn.Module):
        def __init__(self) -> None:
            super().__init__()
            self.conv = nn.Conv1d(hidden, hidden, 3, padding=1)
            self.norm = nn.GroupNorm(1, hidden)
            self.film = nn.Linear(hidden, hidden * 2)

        def forward(self, x: Any, cond: Any) -> Any:
            scale, shift = self.film(cond).chunk(2, dim=1)
            h = self.conv(x) * (1.0 + scale[:, :, None]) + shift[:, :, None]
            return torch.nn.functional.silu(self.norm(h))

    class Policy(nn.Module):
        def __init__(self) -> None:
            super().__init__()
            self.condition = cond_encoder
            self.time = nn.Sequential(Sinusoidal(hidden), nn.Linear(hidden, hidden), nn.SiLU(),
                                      nn.Linear(hidden, hidden))
            self.inp = nn.Conv1d(action_dim, hidden, 1)
            self.blocks = nn.ModuleList(Block() for _ in range(3))
            self.out = nn.Sequential(nn.GroupNorm(1, hidden), nn.SiLU(),
                                     nn.Conv1d(hidden, action_dim, 1))
            self.drop = nn.Dropout(dropout)

        def forward(self, actions: Any, t: Any, state: Any, image: Any = None) -> Any:
            cond = self.condition(state, image) + self.time(t)
            h = self.inp(actions.permute(0, 2, 1))
            for block in self.blocks:
                h = h + self.drop(block(h, cond))
            return self.out(h).permute(0, 2, 1)

    return Policy()


class RobotDiffusionStrategy:
    """机器人 Diffusion Policy-lite（name="robot-diffusion-policy"）。"""

    name = "robot-diffusion-policy"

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
        if hidden % 2:
            hidden += 1
        horizon = max(1, int(hyper.get("horizon", 16) or 16))
        diffusion_steps = max(2, int(hyper.get("diffusion_steps", 50) or 50))
        eval_steps = max(1, int(hyper.get("eval_steps", 10) or 10))
        dropout = float(hyper.get("dropout", 0.1) or 0.1)
        eval_ratio = float(hyper.get("eval_ratio", 0.1) or 0.1)
        seed = int(hyper.get("seed", 42) or 42)
        has_images = any(r.get("image") for r in records)
        use_images = as_bool(hyper.get("use_images"), has_images)
        if use_images and not has_images:
            raise ValueError("use_images=true，但数据集中没有 image 字段")
        image_size = int(ctx.config.image_size or hyper.get("image_size") or 96)
        train_rows, val_rows = split_episodes(records, eval_ratio, seed)
        norm = compute_norm(train_rows)
        train_chunks = chunk_targets(train_rows, horizon)
        val_chunks = chunk_targets(val_rows, horizon) if val_rows else []
        ctx.log(
            f"[ROBOT DP] start samples={len(records)} episodes={len({r['episode_id'] for r in records})} "
            f"stateDim={state_dim} actionDim={action_dim} horizon={horizon} images={use_images}")

        _hfp._report(ctx, "train", 15)
        model = build_diffusion_policy(torch, state_dim, action_dim, hidden, horizon,
                                       use_images, dropout).to(device)
        if getattr(ctx, "resume_dir", None):
            self._restore(torch, model, Path(ctx.resume_dir), device)
            ctx.log(f"检查点已恢复 model={ctx.resume_dir}")
        _beta, _alpha, abar = _betas(torch, diffusion_steps, device)
        opt = torch.optim.AdamW(
            model.parameters(), lr=float(ctx.config.lr),
            weight_decay=float(hyper.get("weight_decay", 1e-4) or 1e-4))
        ctl = TrainControl.from_ctx(ctx, log=ctx.log)
        args = (norm, state_dim, action_dim, hidden, horizon, diffusion_steps,
                eval_steps, use_images, image_size, dropout)
        writer = self._checkpoint_writer(torch, model, *args)
        train_loss = self._loop(ctx, torch, np, model, opt, train_rows, train_chunks, norm,
                                abar, device, image_size, use_images, ctl, writer,
                                diffusion_steps)
        _hfp._report(ctx, "save", 85)
        metrics = {
            "samples": len(records),
            "trainSamples": len(train_rows),
            "evalSamples": len(val_rows),
            "episodes": len({r["episode_id"] for r in records}),
            "stateDim": state_dim,
            "actionDim": action_dim,
            "horizon": horizon,
            "diffusionSteps": diffusion_steps,
            "useImages": use_images,
            "trainLoss": round(train_loss, 6),
            "noiseMSE": round(train_loss, 6),
        }
        if val_chunks:
            metrics.update(self._eval(torch, np, model, val_rows, val_chunks, norm, abar,
                                      device, image_size, use_images, eval_steps))
        if not ctx.main_process:
            _hfp._report(ctx, "cleanup", 99)
            return TrainArtifact(uri="", checksum="", size_bytes=0, files=[], metrics={})
        artifact = self._save(ctx, torch, model, metrics, *args)
        ctx.log(f"[ROBOT DP] done metrics={metrics}")
        return artifact

    def _batch(self, torch: Any, np: Any, rows: list[dict[str, Any]],
               chunks: list[dict[str, Any]], indices: list[int],
               norm: dict[str, list[float]], image_size: int, use_images: bool,
               device: str) -> tuple[Any, Any, Any, Any]:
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
            images = torch.stack([
                image_tensor(torch, np, rows[chunks[i]["index"]]["image"], image_size)
                for i in indices])
        return (states.to(device), targets.to(device), masks.to(device),
                images.to(device) if images is not None else None)

    def _loop(self, ctx: TrainContext, torch: Any, np: Any, model: Any, opt: Any,
              rows: list[dict[str, Any]], chunks: list[dict[str, Any]],
              norm: dict[str, list[float]], abar: Any, device: str, image_size: int,
              use_images: bool, ctl: TrainControl, writer: Any,
              diffusion_steps: int) -> float:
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
                    torch, np, rows, chunks, indices, norm, image_size, use_images, device)
                noise = torch.randn_like(targets)
                t = torch.randint(0, diffusion_steps, (targets.shape[0],), device=device)
                ab = abar[t][:, None, None]
                noisy = ab.sqrt() * targets + (1 - ab).sqrt() * noise
                pred = model(noisy, t, states, images)
                raw = (pred - noise) ** 2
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
              chunks: list[dict[str, Any]], norm: dict[str, list[float]], abar: Any,
              device: str, image_size: int, use_images: bool,
              eval_steps: int) -> dict[str, float]:
        model.eval()
        action_mean = np.asarray(norm["actionMean"], dtype="float64")
        action_std = np.asarray(norm["actionStd"], dtype="float64")
        preds: list[list[float]] = []
        targets: list[list[float]] = []
        batch = 32
        total = max(1, abar.shape[0])
        steps = sorted({int(round(i * (total - 1) / max(1, eval_steps - 1)))
                        for i in range(eval_steps)}, reverse=True)
        with torch.no_grad():
            for start in range(0, len(chunks), batch):
                indices = list(range(start, min(start + batch, len(chunks))))
                states, _, masks, images = self._batch(
                    torch, np, rows, chunks, indices, norm, image_size, use_images, device)
                x = torch.randn((len(indices), chunks[0]["target"].__len__(), len(rows[0]["action"])),
                                device=device)
                for t in steps:
                    tt = torch.full((len(indices),), t, dtype=torch.long, device=device)
                    eps = model(x, tt, states, images)
                    ab = abar[t]
                    x0 = (x - (1 - ab).sqrt() * eps) / ab.sqrt().clamp_min(1e-6)
                    if t > 0:
                        prev = abar[steps[steps.index(t) + 1]] if steps.index(t) + 1 < len(steps) else abar[0]
                        x = prev.sqrt() * x0 + (1 - prev).sqrt() * eps
                    else:
                        x = x0
                pred = x.detach().cpu().numpy().astype("float64")
                pred = pred * action_std + action_mean
                for local, idx in enumerate(indices):
                    chunk = chunks[idx]
                    for h, valid in enumerate(chunk["mask"]):
                        if valid:
                            preds.append(pred[local, h].tolist())
                            targets.append(chunk["target"][h])
        return regression_metrics(preds, targets)

    def _payload(self, torch: Any, model: Any, norm: dict[str, list[float]],
                 state_dim: int, action_dim: int, hidden: int, horizon: int,
                 diffusion_steps: int, eval_steps: int, use_images: bool,
                 image_size: int, dropout: float) -> dict[str, Any]:
        return {
            "state_dict": model.state_dict(),
            "config": {
                "modelType": "diffusion_policy", "stateDim": state_dim,
                "actionDim": action_dim, "hiddenSize": hidden, "horizon": horizon,
                "diffusionSteps": diffusion_steps, "evalSteps": eval_steps,
                "useImages": use_images, "imageSize": image_size, "dropout": dropout,
            },
            "norm": norm,
        }

    def _checkpoint_writer(self, torch: Any, model: Any, norm: dict[str, list[float]],
                           state_dim: int, action_dim: int, hidden: int, horizon: int,
                           diffusion_steps: int, eval_steps: int, use_images: bool,
                           image_size: int, dropout: float) -> Any:
        def writer(ckpt_dir: Path) -> None:
            torch.save(self._payload(torch, model, norm, state_dim, action_dim, hidden,
                                     horizon, diffusion_steps, eval_steps, use_images,
                                     image_size, dropout), str(ckpt_dir / "policy.pt"))
        return writer

    def _restore(self, torch: Any, model: Any, ckpt_dir: Path, device: str) -> None:
        path = ckpt_dir / "policy.pt"
        if not path.is_file():
            raise ValueError(f"Diffusion Policy 检查点缺少 policy.pt: {ckpt_dir}")
        payload = torch.load(path, map_location=device, weights_only=False)
        model.load_state_dict(payload.get("state_dict", payload))

    def _save(self, ctx: TrainContext, torch: Any, model: Any, metrics: dict[str, Any],
              norm: dict[str, list[float]], state_dim: int, action_dim: int, hidden: int,
              horizon: int, diffusion_steps: int, eval_steps: int, use_images: bool,
              image_size: int, dropout: float) -> TrainArtifact:
        out_dir = ctx.work / "adapter"
        out_dir.mkdir(parents=True, exist_ok=True)
        payload = self._payload(torch, model, norm, state_dim, action_dim, hidden,
                                horizon, diffusion_steps, eval_steps, use_images,
                                image_size, dropout)
        torch.save(payload, str(out_dir / "policy.pt"))
        meta = {"strategy": self.name, "task": "robot-diffusion-policy",
                "modality": "robot", "norm": norm, **payload["config"]}
        (out_dir / "robot_meta.json").write_text(
            json.dumps(meta, ensure_ascii=False, indent=2), encoding="utf-8")
        (out_dir / "train_meta.json").write_text(
            json.dumps({"strategy": self.name, **metrics}, ensure_ascii=False, indent=2),
            encoding="utf-8")
        files = sorted(p.relative_to(out_dir).as_posix() for p in out_dir.rglob("*") if p.is_file())
        _hfp._report(ctx, "upload", 92)
        artifact = _hfp._upload(ctx, out_dir, files)
        artifact.metrics.update({"modality": "robot",
                                 "task": "robot-diffusion-policy", **metrics})
        return artifact


register(STRATEGY, "robot-diffusion-policy")(RobotDiffusionStrategy())
