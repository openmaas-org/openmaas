# AI-MaaS - AI Model as a Service Platform
# Copyright (c) 2026 清如许 <solomonxu@163.com>
# SPDX-License-Identifier: Apache-2.0

"""ALOHA Sim rollout 评估（官方 LeRobot ACT policy）。

- 从训练 artifact 读取 policy.pt；
- 固定 seed 运行 ALOHA Sim episode；
- 输出成功率、Wilson 95% 置信区间、推理延迟与步数。
"""

from __future__ import annotations

import json
import math
import os
import statistics
import time
from pathlib import Path
from typing import Any

from model_trainer.config.registry import STRATEGY, register
from model_trainer.training.contracts import TrainContext
from model_trainer.training.strategies.hf_peft import HfPeftStrategy
from model_trainer.training.strategies.robot_common import as_bool
from model_trainer.training.types import TrainArtifact

_hfp = HfPeftStrategy()


def wilson_interval(success: int, total: int, z: float = 1.96) -> list[float]:
    """Wilson 95% 置信区间。"""
    if total <= 0:
        return [0.0, 0.0]
    p = success / total
    denom = 1 + z * z / total
    center = (p + z * z / (2 * total)) / denom
    margin = z * math.sqrt((p * (1 - p) + z * z / (4 * total)) / total) / denom
    return [round(max(0.0, center - margin), 6), round(min(1.0, center + margin), 6)]


def percentile(values: list[float], p: float) -> float:
    """线性插值百分位。"""
    if not values:
        return 0.0
    ordered = sorted(values)
    pos = (len(ordered) - 1) * p
    lo = int(math.floor(pos))
    hi = int(math.ceil(pos))
    if lo == hi:
        return round(ordered[lo], 3)
    return round(ordered[lo] + (ordered[hi] - ordered[lo]) * (pos - lo), 3)


class RobotRolloutEvalStrategy:
    """ALOHA Sim rollout 评估（name="robot-rollout-eval"）。"""

    name = "robot-rollout-eval"

    def train(self, ctx: TrainContext) -> TrainArtifact:
        import numpy as np  # noqa: PLC0415
        import torch  # noqa: PLC0415
        from lerobot.configs.types import FeatureType, NormalizationMode, PolicyFeature
        from lerobot.policies.act.configuration_act import ACTConfig
        from lerobot.policies.act.modeling_act import ACTPolicy

        hyper = dict(getattr(ctx.spec, "hyperparams", None) or {})
        policy_uri = str(hyper.get("policy_uri") or "").strip()
        if not policy_uri:
            raise ValueError("rollout 评估缺少 policy_uri")
        episodes = max(1, int(hyper.get("episodes", 50) or 50))
        seed_start = int(hyper.get("seed_start", 0) or 0)
        max_steps = max(1, int(hyper.get("max_steps", 400) or 400))
        image_size = int(hyper.get("image_size", 96) or 96)
        chunk_size = int(hyper.get("chunk_size", 16) or 16)
        state_dim = int(hyper.get("state_dim", 14) or 14)
        action_dim = int(hyper.get("action_dim", 14) or 14)
        image_key = str(hyper.get("image_key") or "observation.images.top")
        temporal = as_bool(hyper.get("temporal_ensemble"), False)
        device = str(ctx.config.device)
        config_device = "cuda" if device.startswith("cuda") else device

        policy_path, payload = self._download_policy(ctx, torch, policy_uri)
        stats = payload.get("stats") or {}
        policy_meta = payload.get("config") or {}
        saved_use_vae = payload.get("use_vae")
        if saved_use_vae is None:
            saved_use_vae = policy_meta.get("use_vae")
        use_vae = as_bool(hyper.get("use_vae"), as_bool(saved_use_vae, False))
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
            n_action_steps=1 if temporal else chunk_size,
            vision_backbone="resnet18",
            use_vae=use_vae,
            dim_model=int(hyper.get("hidden_size", 256) or 256),
            n_heads=int(hyper.get("n_heads", 8) or 8),
            n_encoder_layers=int(hyper.get("n_encoder_layers", 3) or 3),
            n_decoder_layers=int(hyper.get("n_decoder_layers", 1) or 1),
            dropout=float(hyper.get("dropout", 0.1) or 0.1),
            temporal_ensemble_coeff=0.01 if temporal else None,
        )
        policy = ACTPolicy(config, dataset_stats=stats)
        policy.load_state_dict(payload["state_dict"])
        policy.to(device)
        policy.eval()

        os.environ.setdefault("MUJOCO_GL", "egl")
        import gym_aloha  # noqa: F401, PLC0415
        import gymnasium as gym  # noqa: PLC0415

        successes = 0
        steps_list: list[int] = []
        latency: list[float] = []
        records: list[dict[str, Any]] = []
        ctx.log(f"[ROLLOUT] start episodes={episodes} seedStart={seed_start} device={device} "
                f"policy={policy_uri} temporal={temporal}")
        _hfp._report(ctx, "train", 10)
        for i in range(episodes):
            seed = seed_start + i
            env = gym.make("gym_aloha/AlohaInsertion-v0",
                           obs_type="pixels_agent_pos", render_mode="rgb_array",
                           max_episode_steps=max_steps)
            obs, _ = env.reset(seed=seed)
            policy.reset()
            success = False
            steps = 0
            try:
                for step in range(1, max_steps + 1):
                    batch = self._batch(torch, obs, device, image_size, image_key)
                    begin = time.perf_counter()
                    action = policy.select_action(batch)
                    latency.append((time.perf_counter() - begin) * 1000)
                    act = action.detach().cpu().numpy().reshape(-1)
                    obs, _, terminated, truncated, info = env.step(np.clip(act, -1.0, 1.0))
                    steps = step
                    if info.get("is_success") or terminated or truncated:
                        success = bool(info.get("is_success", False))
                        break
            finally:
                env.close()
            successes += int(success)
            steps_list.append(steps)
            records.append({"seed": seed, "success": success, "steps": steps})
            _hfp._report(ctx, "train", min(80, 10 + int(70 * (i + 1) / episodes)),
                         i + 1, episodes, {"successRate": round(successes / (i + 1), 6)})
            if i % 5 == 0 or i == episodes - 1:
                ctx.log(f"[ROLLOUT] episodes={i + 1}/{episodes} seed={seed} success={success} "
                        f"steps={steps} currentSuccess={successes/(i+1):.3f}")

        rate = successes / episodes
        metrics = {
            "episodes": episodes,
            "successCount": successes,
            "successRate": round(rate, 6),
            "confidenceInterval95": wilson_interval(successes, episodes),
            "meanSteps": round(statistics.fmean(steps_list), 2) if steps_list else 0.0,
            "inferenceLatencyMs": {
                "p50": percentile(latency, 0.50),
                "p95": percentile(latency, 0.95),
                "mean": round(statistics.fmean(latency), 3) if latency else 0.0,
            },
            "seeds": [seed_start, seed_start + episodes - 1],
            "temporalEnsemble": temporal,
            "useVae": use_vae,
            "policyUri": policy_uri,
        }
        _hfp._report(ctx, "save", 90)
        artifact = self._save(ctx, metrics, records)
        ctx.log(f"[ROLLOUT] done metrics={metrics}")
        return artifact

    def _download_policy(self, ctx: TrainContext, torch: Any, uri: str) -> tuple[Path, dict[str, Any]]:
        from maas_runtime.storage import MinioStorage  # noqa: PLC0415

        bucket, key = MinioStorage.parse_uri(uri)
        dest = Path(ctx.work) / "eval_policy"
        dest.mkdir(parents=True, exist_ok=True)
        if key.endswith(".pt"):
            target = dest / "policy.pt"
            ctx.storage.download(bucket, key, target)
        else:
            ctx.storage.download_prefix(bucket, key.rstrip("/") + "/policy.pt", dest)
            target = dest / "policy.pt"
        if not target.is_file():
            raise FileNotFoundError(f"policy.pt 未下载成功: {target}")
        payload = torch.load(target, map_location="cpu", weights_only=False)
        return target, payload

    def _batch(self, torch: Any, obs: dict[str, Any], device: str,
               image_size: int, image_key: str) -> dict[str, Any]:
        state = obs.get("agent_pos")
        pixels = obs.get("pixels") or {}
        image = pixels.get("top")
        if state is None or image is None:
            raise ValueError(f"ALOHA observation 缺少 agent_pos/top: {list(obs)}")
        state_t = torch.tensor(state, dtype=torch.float32).unsqueeze(0).to(device)
        img = torch.from_numpy(image).permute(2, 0, 1).float().unsqueeze(0).to(device) / 255.0
        if img.shape[-1] != image_size or img.shape[-2] != image_size:
            img = torch.nn.functional.interpolate(
                img, size=(image_size, image_size), mode="bilinear", align_corners=False)
        return {"observation.state": state_t, image_key: img}

    def _save(self, ctx: TrainContext, metrics: dict[str, Any],
              records: list[dict[str, Any]]) -> TrainArtifact:
        out_dir = Path(ctx.work) / "eval"
        out_dir.mkdir(parents=True, exist_ok=True)
        (out_dir / "eval_metrics.json").write_text(
            json.dumps(metrics, ensure_ascii=False, indent=2), encoding="utf-8")
        with open(out_dir / "eval_episodes.jsonl", "w", encoding="utf-8") as handle:
            for row in records:
                handle.write(json.dumps(row, ensure_ascii=False) + "\n")
        files = sorted(p.relative_to(out_dir).as_posix() for p in out_dir.rglob("*") if p.is_file())
        _hfp._report(ctx, "upload", 95)
        artifact = _hfp._upload(ctx, out_dir, files)
        artifact.metrics.update({"modality": "robot", "task": "robot-rollout-eval", **metrics})
        return artifact


register(STRATEGY, "robot-rollout-eval")(RobotRolloutEvalStrategy())
