# AI-MaaS - AI Model as a Service Platform
# Copyright (c) 2026 清如许 <solomonxu@163.com>
# SPDX-License-Identifier: Apache-2.0

"""官方 LeRobot ACT 正式训练。

在平台镜像/ROCm 节点完成 ACT 训练，产物供 rollout 评估使用。
"""

from __future__ import annotations

import json
import random
import time
from pathlib import Path
from typing import Any

from model_trainer.config.registry import STRATEGY, register
from model_trainer.training.contracts import TrainContext
from model_trainer.training.control import TrainControl
from model_trainer.training.strategies.hf_peft import HfPeftStrategy
from model_trainer.training.strategies.robot_common import (
    as_bool,
    chunk_targets,
    compute_norm,
    load_image_cache,
    split_episodes,
)
from model_trainer.training.types import TrainArtifact

_hfp = HfPeftStrategy()


class RobotACTOfficialStrategy:
    """官方 LeRobot ACT 正式训练（name="robot-act-official"）。"""

    name = "robot-act-official"

    def train(self, ctx: TrainContext) -> TrainArtifact:
        import numpy as np  # noqa: PLC0415
        import torch  # noqa: PLC0415
        from lerobot.configs.types import FeatureType, NormalizationMode, PolicyFeature
        from lerobot.policies.act.configuration_act import ACTConfig
        from lerobot.policies.act.modeling_act import ACTPolicy

        hyper = dict(getattr(ctx.spec, "hyperparams", None) or {})
        records = [r for r in ctx.records if r.get("state") and r.get("action")]
        if not records:
            raise ValueError("机器人数据为空：需要 state/action 时间步")
        state_dim = len(records[0]["state"])
        action_dim = len(records[0]["action"])
        image_key = next((str(r["video_key"]) for r in records if r.get("video_key")),
                         "observation.images.top")
        use_images = as_bool(hyper.get("use_images"), any(r.get("image") for r in records))
        if not use_images:
            raise ValueError("官方 ACT spike 当前要求图像输入")
        image_size = int(hyper.get("image_size", 96) or 96)
        use_vae = as_bool(hyper.get("use_vae"), True)
        max_steps = max(1, int(hyper.get("max_steps", 100) or 100))
        batch_size = max(1, int(ctx.config.per_device_batch_size or 8))
        chunk_size = max(1, int(hyper.get("chunk_size", 16) or 16))
        eval_ratio = float(hyper.get("eval_ratio", 0.1) or 0.1)
        seed = int(hyper.get("seed", 42) or 42)
        lr = float(hyper.get("lr", ctx.config.lr) or ctx.config.lr)
        weight_decay = float(hyper.get("weight_decay", 1e-4) or 1e-4)
        device = str(ctx.config.device)
        config_device = "cuda" if device.startswith("cuda") else device

        train_rows, val_rows = split_episodes(records, eval_ratio, seed)
        train_chunks = chunk_targets(train_rows, chunk_size)
        val_chunks = chunk_targets(val_rows, chunk_size) if val_rows else []
        image_cache = load_image_cache(np, train_rows, image_size)
        val_cache = load_image_cache(np, val_rows, image_size) if val_rows else None
        stats = self._stats(torch, np, train_rows, image_cache, image_key, image_size)
        image_mean = image_cache.astype("float32").mean(axis=(0, 2, 3)) / 255.0
        image_std = image_cache.astype("float32").std(axis=(0, 2, 3)) / 255.0
        stats[image_key] = {
            "mean": torch.tensor(image_mean.reshape(3, 1, 1)),
            "std": torch.tensor(np.maximum(image_std, 1e-6).reshape(3, 1, 1)),
        }
        config = ACTConfig(
            input_features={
                "observation.state": PolicyFeature(FeatureType.STATE, (state_dim,)),
                image_key: PolicyFeature(FeatureType.VISUAL, (3, image_size, image_size)),
            },
            output_features={"action": PolicyFeature(FeatureType.ACTION, (action_dim,))},
            normalization_mapping={
                FeatureType.VISUAL: NormalizationMode.MEAN_STD,
                FeatureType.STATE: NormalizationMode.MEAN_STD,
                FeatureType.ACTION: NormalizationMode.MEAN_STD,
            },
            device=config_device,
            chunk_size=chunk_size,
            n_action_steps=chunk_size,
            vision_backbone="resnet18",
            use_vae=use_vae,
            dim_model=int(hyper.get("hidden_size", 256) or 256),
            n_heads=int(hyper.get("n_heads", 8) or 8),
            n_encoder_layers=int(hyper.get("n_encoder_layers", 3) or 3),
            n_decoder_layers=int(hyper.get("n_decoder_layers", 1) or 1),
            dropout=float(hyper.get("dropout", 0.1) or 0.1),
            optimizer_lr=lr,
            optimizer_weight_decay=weight_decay,
        )
        policy = ACTPolicy(config, dataset_stats=stats).to(device)
        optimizer = torch.optim.AdamW(policy.parameters(), lr=lr, weight_decay=weight_decay)
        ctl = TrainControl.from_ctx(ctx, log=ctx.log)
        writer = self._checkpoint_writer(torch, policy, config, stats)
        use_amp = str(ctx.config.precision).lower() in ("bf16", "fp16")
        amp_dtype = torch.bfloat16 if str(ctx.config.precision).lower() == "bf16" else torch.float16

        ctx.log(
            f"[ACT OFFICIAL] start samples={len(records)} trainSteps={max_steps} "
            f"stateDim={state_dim} actionDim={action_dim} imageKey={image_key} "
            f"chunk={chunk_size} batch={batch_size} amp={use_amp} device={device}")
        _hfp._report(ctx, "train", 15)
        rng = random.Random(seed)
        step_times: list[float] = []
        last_loss = 0.0
        start = time.perf_counter()
        policy.train()
        for step in range(1, max_steps + 1):
            step_start = time.perf_counter()
            indices = [rng.randrange(len(train_chunks)) for _ in range(batch_size)]
            batch = self._batch(torch, np, train_rows, train_chunks, indices,
                                image_cache, image_key, chunk_size, device)
            optimizer.zero_grad(set_to_none=True)
            if use_amp:
                with torch.autocast(device_type="cuda", dtype=amp_dtype):
                    loss, loss_dict = policy(batch)
            else:
                loss, loss_dict = policy(batch)
            loss.backward()
            optimizer.step()
            last_loss = float(loss.detach().cpu())
            step_times.append(time.perf_counter() - step_start)
            directives = ctl.tick(step=step, optimizer=optimizer)
            if directives.save:
                ctl.save(writer, step=step, reason=directives.reason)
            if directives.stop:
                break
            if step % 10 == 0 or step == max_steps:
                step_ms = sum(step_times) / max(1, len(step_times)) * 1000
                pct = min(80, int(15 + 65 * step / max_steps))
                _hfp._report(ctx, "train", pct, step, max_steps,
                             {"loss": round(last_loss, 6), "l1_loss": round(float(loss_dict.get("l1_loss", 0)), 6)})
                ctx.log(f"[ACT OFFICIAL] step={step}/{max_steps} loss={last_loss:.6f} stepMs={step_ms:.1f}")

        val_loss = self._val(torch, np, policy, val_rows, val_chunks, val_cache,
                             image_key, chunk_size, device, use_amp, amp_dtype)
        elapsed = time.perf_counter() - start
        peak = torch.cuda.max_memory_allocated() / 1024 ** 2 if torch.cuda.is_available() else 0
        metrics = {
            "official": True,
            "trainSteps": min(max_steps, len(step_times)),
            "trainLoss": round(last_loss, 6),
            "valLoss": round(val_loss, 6),
            "stepTimeMs": round(sum(step_times) / max(1, len(step_times)) * 1000, 2),
            "samplesPerSec": round(len(step_times) * batch_size / max(elapsed, 1e-6), 2),
            "peakVramMb": round(peak, 1),
            "params": sum(p.numel() for p in policy.parameters()),
            "stateDim": state_dim,
            "actionDim": action_dim,
            "imageKey": image_key,
            "chunkSize": chunk_size,
            "batchSize": batch_size,
            "amp": use_amp,
            "useVae": use_vae,
        }
        _hfp._report(ctx, "save", 85)
        if not ctx.main_process:
            _hfp._report(ctx, "cleanup", 99)
            return TrainArtifact(uri="", checksum="", size_bytes=0, files=[], metrics={})
        artifact = self._save(ctx, torch, policy, config, stats, metrics)
        ctx.log(f"[ACT OFFICIAL] done metrics={metrics}")
        return artifact

    def _stats(self, torch: Any, np: Any, rows: list[dict[str, Any]],
               image_cache: Any, image_key: str, image_size: int) -> dict[str, dict[str, Any]]:
        norm = compute_norm(rows)
        return {
            "observation.state": {
                "mean": torch.tensor(norm["stateMean"]),
                "std": torch.tensor(norm["stateStd"]),
            },
            "action": {
                "mean": torch.tensor(norm["actionMean"]),
                "std": torch.tensor(norm["actionStd"]),
            },
        }

    def _batch(self, torch: Any, np: Any, rows: list[dict[str, Any]],
               chunks: list[dict[str, Any]], indices: list[int], image_cache: Any,
               image_key: str, chunk_size: int, device: str) -> dict[str, Any]:
        states = torch.tensor([rows[chunks[i]["index"]]["state"] for i in indices], dtype=torch.float32)
        actions = torch.tensor([chunks[i]["target"] for i in indices], dtype=torch.float32)
        masks = torch.tensor([chunks[i]["mask"] for i in indices], dtype=torch.bool)
        images = torch.from_numpy(image_cache[[chunks[i]["index"] for i in indices]].copy()).float() / 255.0
        return {
            "observation.state": states.to(device),
            image_key: images.to(device),
            "action": actions.to(device),
            "action_is_pad": ~masks.to(device),
        }

    def _val(self, torch: Any, np: Any, policy: Any, rows: list[dict[str, Any]],
             chunks: list[dict[str, Any]], cache: Any, image_key: str,
             chunk_size: int, device: str, use_amp: bool, amp_dtype: Any) -> float:
        if not chunks or cache is None:
            return 0.0
        # LeRobot ACT 的 VAE 分支只在 model.training=True 时返回 latent/KL；
        # 验证时临时进入训练模式以复用同一 loss，结束后恢复原状态。
        was_training = policy.training
        policy.train()
        try:
            with torch.no_grad():
                batch = self._batch(torch, np, rows, chunks, list(range(min(8, len(chunks)))),
                                    cache, image_key, chunk_size, device)
                if use_amp:
                    with torch.autocast(device_type="cuda", dtype=amp_dtype):
                        loss, _ = policy(batch)
                else:
                    loss, _ = policy(batch)
        finally:
            policy.train(was_training)
        return float(loss.detach().cpu())

    def _checkpoint_writer(self, torch: Any, policy: Any, config: Any, stats: Any) -> Any:
        def writer(ckpt_dir: Path) -> None:
            torch.save({"state_dict": policy.state_dict(),
                        "config": config.to_dict() if hasattr(config, "to_dict") else {},
                        "use_vae": bool(config.use_vae),
                        "stats": stats}, str(ckpt_dir / "policy.pt"))
        return writer

    def _save(self, ctx: TrainContext, torch: Any, policy: Any, config: Any,
              stats: Any, metrics: dict[str, Any]) -> TrainArtifact:
        out_dir = ctx.work / "adapter"
        out_dir.mkdir(parents=True, exist_ok=True)
        torch.save({"state_dict": policy.state_dict(),
                    "config": config.to_dict() if hasattr(config, "to_dict") else {},
                    "use_vae": bool(config.use_vae),
                    "stats": stats}, str(out_dir / "policy.pt"))
        (out_dir / "robot_meta.json").write_text(json.dumps({
            "strategy": self.name, "policy": "lerobot-act-official",
            "task": "robot-act-official", "modality": "robot",
            "official": True, "useVae": metrics.get("useVae"), "stats": {k: {kk: vv.tolist() if hasattr(vv, "tolist") else vv
                                             for kk, vv in v.items()} for k, v in stats.items()},
        }, ensure_ascii=False, indent=2), encoding="utf-8")
        (out_dir / "train_meta.json").write_text(
            json.dumps({"strategy": self.name, **metrics}, ensure_ascii=False, indent=2),
            encoding="utf-8")
        files = sorted(p.relative_to(out_dir).as_posix() for p in out_dir.rglob("*") if p.is_file())
        _hfp._report(ctx, "upload", 92)
        artifact = _hfp._upload(ctx, out_dir, files)
        artifact.metrics.update({"modality": "robot", "task": "robot-act-official", **metrics})
        return artifact


register(STRATEGY, "robot-act-official")(RobotACTOfficialStrategy())
