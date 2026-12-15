# AI-MaaS - AI Model as a Service Platform
# Copyright (c) 2026 清如许 <solomonxu@163.com>
# SPDX-License-Identifier: Apache-2.0

"""视频到视频扩散 LoRA（V2V，如视频超分/复原）。

- **条件注入**：源帧经 VAE 编码的潜变量与加噪目标潜变量在**通道维拼接**
  （``unet.conv_in`` 4→8 通道：原 4 通道复制权重、新增 4 通道零初始化），无需 ControlNet；
- **可选时序模块**（``temporal=true``，默认关）：零初始化深度 3D 卷积的时序残差，
  在 clip 内帧维做轻量时序混合（AnimateDiff 简化版），初始等价恒等；
- 训练：目标帧加噪 → UNet 预测噪声（MSE）；UNet LoRA（``to_q/k/v/to_out.0``）+ conv_in 新增通道；
- 评测：留出 clip 的**一步 x0 重建** PSNR 与 SSIM。
"""

from __future__ import annotations

import json
import logging
from pathlib import Path
from typing import Any

from model_trainer.training.checkpoint import restore_peft, restore_state_dict
from model_trainer.training.control import TrainControl
from model_trainer.config.registry import STRATEGY, register
from model_trainer.training.contracts import TrainContext
from model_trainer.training.strategies.hf_peft import HfPeftStrategy
from model_trainer.training.types import TrainArtifact

logger = logging.getLogger(__name__)

_hfp = HfPeftStrategy()
_UNET_TARGETS = ("to_q", "to_k", "to_v", "to_out.0")
_DEFAULT_PROMPT = "a high quality video frame"
_LATENT_SCALE = 0.18215
_EVAL_TIMESTEP = 400


def psnr(a: Any, b: Any) -> float:
    """两图 PSNR（输入范围 0..1）。"""
    import numpy as np  # noqa: PLC0415

    a = np.asarray(a, dtype="float64")
    b = np.asarray(b, dtype="float64")
    mse = float(np.mean((a - b) ** 2))
    return 99.0 if mse <= 1e-12 else float(10.0 * np.log10(1.0 / mse))


def ssim(a: Any, b: Any, win: int = 7) -> float:
    """灰度 SSIM（均匀窗；输入范围 0..1）。"""
    import numpy as np  # noqa: PLC0415
    from scipy.ndimage import uniform_filter  # noqa: PLC0415

    a = np.asarray(a, dtype="float64")
    b = np.asarray(b, dtype="float64")
    if a.ndim == 3:
        a = a.mean(axis=2)
        b = b.mean(axis=2)
    mu_a, mu_b = uniform_filter(a, win), uniform_filter(b, win)
    va = uniform_filter(a * a, win) - mu_a ** 2
    vb = uniform_filter(b * b, win) - mu_b ** 2
    cov = uniform_filter(a * b, win) - mu_a * mu_b
    c1, c2 = 0.01 ** 2, 0.03 ** 2
    score = ((2 * mu_a * mu_b + c1) * (2 * cov + c2)) / ((mu_a ** 2 + mu_b ** 2 + c1) * (va + vb + c2))
    return float(score.mean())


def frame_chunks(total: int, frame_batch: int) -> list[tuple[int, int]]:
    """把 ``total`` 帧切成若干 [start, end) 区间；``frame_batch<=0`` 表示不切分。"""
    if total <= 0:
        return []
    size = total if frame_batch <= 0 else max(1, min(frame_batch, total))
    return [(i, min(i + size, total)) for i in range(0, total, size)]


@register(STRATEGY, "video-diffusion-lora")
class VideoDiffusionLoraStrategy:
    """视频到视频扩散 LoRA（name="video-diffusion-lora"）。"""

    name = "video-diffusion-lora"

    def train(self, ctx: TrainContext) -> TrainArtifact:
        _hfp._report(ctx, "model", 5)
        return self._train_v2v(ctx)

    # ---- 组合入口（拆分以满足 LLOC） ----
    def _train_v2v(self, ctx: TrainContext) -> TrainArtifact:
        import torch  # noqa: PLC0415
        from diffusers import AutoencoderKL, DDPMScheduler, UNet2DConditionModel  # noqa: PLC0415
        from transformers import CLIPTextModel, CLIPTokenizer  # noqa: PLC0415

        hyper = dict(getattr(ctx.spec, "hyperparams", None) or {})
        res = int(getattr(ctx.config, "image_size", 0) or 0) or 256
        frames = max(2, int(hyper.get("num_frames", 8) or 8))
        temporal = bool(hyper.get("temporal", False))
        prompt = str(hyper.get("prompt") or _DEFAULT_PROMPT)
        frame_batch = int(hyper.get("frame_batch", 0) or 0)
        clips = ctx.records
        ctx.log(f"[V2V] start clips={len(clips)} frames={frames} res={res} "
                f"temporal={temporal} frameBatch={frame_batch or 'all'} model={ctx.base_src}")

        vae = AutoencoderKL.from_pretrained(ctx.base_src, subfolder="vae")
        unet = UNet2DConditionModel.from_pretrained(ctx.base_src, subfolder="unet")
        tok = CLIPTokenizer.from_pretrained(ctx.base_src, subfolder="tokenizer")
        text_encoder = CLIPTextModel.from_pretrained(ctx.base_src, subfolder="text_encoder")
        sched = DDPMScheduler.from_pretrained(ctx.base_src, subfolder="scheduler")
        conv_in = self._expand_conv_in(torch, unet)
        temporal_mod = self._temporal_module(torch, int(unet.config.in_channels), hyper) if temporal else None
        unet = self._wrap_lora(ctx, unet)
        vae.requires_grad_(False)
        text_encoder.requires_grad_(False)
        device = ctx.config.device
        modules = [vae, text_encoder, unet, conv_in] + ([temporal_mod] if temporal_mod else [])
        for m in modules:
            m.to(device)
        _hfp._report(ctx, "lora", 10)

        with torch.no_grad():
            ids = tok([prompt], return_tensors="pt").input_ids.to(device)
            text_emb = text_encoder(ids)[0]
        params = [p for p in unet.parameters() if p.requires_grad] + list(conv_in.parameters())
        if temporal_mod is not None:
            params += list(temporal_mod.parameters())
        opt = torch.optim.AdamW(params, lr=float(ctx.config.lr))
        val = max(1, int(len(clips) * float(hyper.get("val_ratio", 0.2) or 0.2)))
        val_clips, train_clips = clips[:val], clips[val:] or clips
        self._restore(ctx, torch, unet, conv_in, temporal_mod)
        ctl = TrainControl.from_ctx(ctx, log=ctx.log)
        loss = self._loop(ctx, torch, unet, vae, conv_in, temporal_mod, sched, text_emb, opt,
                          train_clips, device, res, frames, ctl, frame_batch)
        _hfp._report(ctx, "save", 85)
        metrics = {"clips": len(clips), "trainLoss": round(loss, 6)}
        metrics.update(self._eval(ctx, torch, unet, vae, conv_in, temporal_mod, sched, text_emb,
                                  val_clips, device, res, frames, frame_batch))
        if not ctx.main_process:
            _hfp._report(ctx, "cleanup", 99)
            return TrainArtifact(uri="", checksum="", size_bytes=0, files=[], metrics={})
        artifact = self._save(ctx, torch, unet, conv_in, temporal_mod, metrics)
        ctx.log(f"[V2V] done metrics={metrics}")
        return artifact

    def _expand_conv_in(self, torch: Any, unet: Any) -> Any:
        """conv_in 4→8 通道（原通道复制权重、新增通道零初始化）。"""
        old = unet.conv_in
        new = torch.nn.Conv2d(old.in_channels * 2, old.out_channels, old.kernel_size,
                              stride=old.stride, padding=old.padding)
        with torch.no_grad():
            new.weight.zero_()
            if new.bias is not None:
                new.bias.zero_()
            new.weight[:, : old.in_channels].copy_(old.weight)
            if old.bias is not None and new.bias is not None:
                new.bias.copy_(old.bias)
        unet.conv_in = new
        return new

    def _temporal_module(self, torch: Any, channels: int, hyper: dict[str, Any]) -> Any:
        """零初始化深度 3D 卷积的时序残差（帧维混合；初始恒等）。

        输入输出均为 ``[B, T, C, H, W]``（内部转成 Conv3d 的 ``[B, C, T, H, W]``）。
        """
        k = max(3, int(hyper.get("temporal_kernel", 3) or 3))

        class TemporalResidual(torch.nn.Module):
            def __init__(self) -> None:
                super().__init__()
                self.dw = torch.nn.Conv3d(channels, channels, (k, 1, 1),
                                          padding=(k // 2, 0, 0), groups=channels)
                self.proj = torch.nn.Conv3d(channels, channels, 1)
                torch.nn.init.zeros_(self.proj.weight)
                torch.nn.init.zeros_(self.proj.bias)

            def forward(self, x: Any) -> Any:
                y = x.permute(0, 2, 1, 3, 4)                     # [B,T,C,H,W] → [B,C,T,H,W]
                y = y + self.proj(self.dw(y))
                return y.permute(0, 2, 1, 3, 4)

        return TemporalResidual()

    def _wrap_lora(self, ctx: TrainContext, unet: Any) -> Any:
        from peft import LoraConfig, get_peft_model  # noqa: PLC0415

        return get_peft_model(unet, LoraConfig(
            r=ctx.config.lora.r, lora_alpha=ctx.config.lora.alpha,
            lora_dropout=ctx.config.lora.dropout, target_modules=list(_UNET_TARGETS)))

    def _frames_tensor(self, torch: Any, paths: list[str], res: int) -> Any:
        """帧路径 → [T,3,H,W] 张量（[-1,1]），均匀取 ``res`` 尺寸。"""
        import numpy as np  # noqa: PLC0415
        from PIL import Image  # noqa: PLC0415

        arrs = [np.asarray(Image.open(p).convert("RGB").resize((res, res)), dtype="float32") / 127.5 - 1.0
                for p in paths]
        return torch.tensor(np.stack(arrs)).permute(0, 3, 1, 2)

    def _latents(self, torch: Any, vae: Any, x: Any, temporal_mod: Any) -> Any:
        """VAE 编码（可选时序残差）。"""
        lat = vae.encode(x).latent_dist.sample() * _LATENT_SCALE
        if temporal_mod is not None:
            lat = temporal_mod(lat.unsqueeze(0)).squeeze(0)
        return lat

    def _step(self, torch: Any, unet: Any, sched: Any, text_emb: Any, src_lat: Any,
              tgt_lat: Any, device: str, frame_batch: int = 0) -> float:
        """单 clip 一步训练（按 ``frame_batch`` 分块前向/反传，降低显存峰值）。

        时序模块已在潜变量阶段应用（跨帧混合），分块仅作用于 UNet 前向/反传。
        """
        spans = frame_chunks(int(tgt_lat.shape[0]), frame_batch)
        total = 0.0
        for start, end in spans:
            tgt = tgt_lat[start:end]
            noise = torch.randn_like(tgt)
            ts = torch.randint(0, sched.config.num_train_timesteps, (end - start,),
                               device=device).long()
            noisy = sched.add_noise(tgt, noise, ts)
            cond = torch.cat([noisy, src_lat[start:end]], dim=1)
            pred = unet(cond, ts, encoder_hidden_states=text_emb.expand(end - start, -1, -1)).sample
            loss = torch.nn.functional.mse_loss(pred, noise) / max(1, len(spans))
            loss.backward()
            total += float(loss.detach().cpu())
        return total

    def _restore(self, ctx: TrainContext, torch: Any, unet: Any, conv_in: Any,
                 temporal_mod: Any) -> None:
        """从共享检查点目录恢复权重（优化器/调度器不恢复）。"""
        ckpt = getattr(ctx, "resume_dir", None)
        if not ckpt:
            return
        restore_peft(unet, ckpt)
        restore_state_dict(conv_in, Path(ckpt) / "conv_in.pt")
        if temporal_mod is not None:
            restore_state_dict(temporal_mod, Path(ckpt) / "temporal.pt")

    def _checkpoint_writer(self, torch: Any, unet: Any, conv_in: Any, temporal_mod: Any) -> Any:
        """检查点写入器（LoRA adapter + conv_in 增量 + 可选时序模块）。"""
        def writer(ckpt_dir: Path) -> None:
            unet.save_pretrained(str(ckpt_dir))
            torch.save(conv_in.state_dict(), str(ckpt_dir / "conv_in.pt"))
            if temporal_mod is not None:
                torch.save(temporal_mod.state_dict(), str(ckpt_dir / "temporal.pt"))
        return writer

    def _loop(self, ctx: TrainContext, torch: Any, unet: Any, vae: Any, conv_in: Any,
              temporal_mod: Any, sched: Any, text_emb: Any, opt: Any,
              clips: list[dict[str, Any]], device: str, res: int, frames: int,
              ctl: TrainControl, frame_batch: int = 0) -> float:
        epochs = max(1, int(ctx.config.epochs))
        writer = self._checkpoint_writer(torch, unet, conv_in, temporal_mod)
        last, step = 0.0, 0
        for epoch in range(epochs):
            unet.train()
            total, steps = 0.0, 0
            for rec in clips:
                src = self._frames_tensor(torch, rec["source"][:frames], res).to(device)
                tgt = self._frames_tensor(torch, rec["target"][:frames], res).to(device)
                with torch.no_grad():
                    src_lat = self._latents(torch, vae, src, temporal_mod)
                    tgt_lat = self._latents(torch, vae, tgt, temporal_mod)
                opt.zero_grad(set_to_none=True)
                loss = self._step(torch, unet, sched, text_emb.to(device), src_lat, tgt_lat,
                                  device, frame_batch)
                opt.step()
                total += float(loss)
                steps += 1
                step += 1
                directives = ctl.tick(step=step, epoch=epoch + 1, optimizer=opt)
                if directives.save:
                    ctl.save(writer, step=step, epoch=epoch + 1, reason=directives.reason)
                if directives.stop:
                    last = total / max(1, steps)
                    _hfp._report(ctx, "train", int(15 + 65 * (epoch + 1) / epochs), epoch + 1,
                                 epochs, {"loss": round(last, 6)})
                    return last
            last = total / max(1, steps)
            _hfp._report(ctx, "train", int(15 + 65 * (epoch + 1) / epochs), epoch + 1, epochs,
                         {"loss": round(last, 6)})
        return last

    def _reconstruct(self, torch: Any, unet: Any, vae: Any, sched: Any, text_emb: Any,
                     src_lat: Any, tgt_lat: Any, device: str, frame_batch: int = 0) -> Any:
        """一步 x0 重建（固定时间步 + 固定噪声，保证可复现）。"""
        n = int(tgt_lat.shape[0])
        gen = torch.Generator(device=device).manual_seed(1234)
        step = min(_EVAL_TIMESTEP, sched.config.num_train_timesteps - 1)
        outs = []
        for start, end in frame_chunks(n, frame_batch):
            m = end - start
            tgt = tgt_lat[start:end]
            noise = torch.randn(tgt.shape, generator=gen, device=device, dtype=tgt.dtype)
            ts = torch.full((m,), step, device=device).long()
            noisy = sched.add_noise(tgt, noise, ts)
            pred = unet(torch.cat([noisy, src_lat[start:end]], dim=1), ts,
                        encoder_hidden_states=text_emb.expand(m, -1, -1)).sample
            alpha = sched.alphas_cumprod[ts].view(m, 1, 1, 1)
            x0 = (noisy - (1 - alpha).sqrt() * pred) / alpha.sqrt()
            outs.append(vae.decode(x0 / _LATENT_SCALE).sample)
        return torch.cat(outs, dim=0) if len(outs) > 1 else outs[0]

    def _eval(self, ctx: TrainContext, torch: Any, unet: Any, vae: Any, conv_in: Any,
              temporal_mod: Any, sched: Any, text_emb: Any, clips: list[dict[str, Any]],
              device: str, res: int, frames: int, frame_batch: int = 0) -> dict[str, Any]:
        if not clips:
            return {}
        import numpy as np  # noqa: PLC0415

        ps, ss = [], []
        unet.eval()
        with torch.no_grad():
            for rec in clips:
                src = self._frames_tensor(torch, rec["source"][:frames], res).to(device)
                tgt = self._frames_tensor(torch, rec["target"][:frames], res).to(device)
                src_lat = self._latents(torch, vae, src, temporal_mod)
                tgt_lat = self._latents(torch, vae, tgt, temporal_mod)
                rec_imgs = self._reconstruct(torch, unet, vae, sched, text_emb.to(device),
                                             src_lat, tgt_lat, device, frame_batch)
                rec_arr = ((rec_imgs.clamp(-1, 1) + 1) / 2).permute(0, 2, 3, 1).cpu().numpy()
                tgt_arr = ((tgt + 1) / 2).permute(0, 2, 3, 1).cpu().numpy()
                for i in range(rec_arr.shape[0]):
                    ps.append(psnr(rec_arr[i], tgt_arr[i]))
                    ss.append(ssim(rec_arr[i], tgt_arr[i]))
        return {"psnr": round(float(np.mean(ps)), 4), "ssim": round(float(np.mean(ss)), 6)}

    def _save(self, ctx: TrainContext, torch: Any, unet: Any, conv_in: Any,
              temporal_mod: Any, metrics: dict[str, Any]) -> TrainArtifact:
        out_dir = ctx.work / "adapter"
        out_dir.mkdir(parents=True, exist_ok=True)
        unet.save_pretrained(str(out_dir))
        torch.save(conv_in.state_dict(), str(out_dir / "conv_in.pt"))
        if temporal_mod is not None:
            torch.save(temporal_mod.state_dict(), str(out_dir / "temporal.pt"))
        (out_dir / "train_meta.json").write_text(
            json.dumps({"strategy": self.name, **metrics}, ensure_ascii=False), encoding="utf-8")
        files = sorted(p.relative_to(out_dir).as_posix() for p in out_dir.rglob("*") if p.is_file())
        _hfp._report(ctx, "upload", 92)
        artifact = _hfp._upload(ctx, out_dir, files)
        artifact.metrics.update({"modality": "video", "task": "video-to-video", **metrics})
        return artifact


register(STRATEGY, "video-diffusion-lora")(VideoDiffusionLoraStrategy())
