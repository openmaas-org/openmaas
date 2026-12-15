# AI-MaaS - AI Model as a Service Platform
# Copyright (c) 2026 清如许 <solomonxu@163.com>
# SPDX-License-Identifier: Apache-2.0

"""多视图扩散 LoRA（Zero123 风格，image-to-3D / 新视角合成）。

- 条件：参考视图像素经 CLIP 视觉编码 + 线性投影，拼接为额外 token 到文本 embedding
  （Zero123 思路）；UNet 交叉注意力维度由投影对齐，兼容 tiny SD 与 SD1.5；
- 训练：目标视图加噪 → UNet 预测噪声（MSE）；UNet LoRA（to_q/k/v/out.0）+ 投影可训练；
- 评测：留出视图**一步 x0 重建**的 PSNR（可选 LPIPS）；产物 adapter + projection + meta。
"""

from __future__ import annotations

import json
import logging
from pathlib import Path
from typing import Any

from model_trainer.training.control import TrainControl
from model_trainer.training.checkpoint import restore_peft, restore_state_dict
from model_trainer.config.registry import STRATEGY, register
from model_trainer.training.contracts import TrainContext
from model_trainer.training.strategies.hf_peft import HfPeftStrategy
from model_trainer.training.types import TrainArtifact

logger = logging.getLogger(__name__)

_hfp = HfPeftStrategy()
_UNET_TARGETS = ("to_q", "to_k", "to_v", "to_out.0")
_DEFAULT_PROMPT = "a 3d render of an object"
_DEFAULT_CLIP = "openai/clip-vit-large-patch14"


def psnr(a: Any, b: Any) -> float:
    """两图 PSNR（输入范围 0..1 的 float 数组）。"""
    import numpy as np  # noqa: PLC0415

    a = np.asarray(a, dtype="float64")
    b = np.asarray(b, dtype="float64")
    mse = float(np.mean((a - b) ** 2))
    return 99.0 if mse <= 1e-12 else float(10.0 * np.log10(1.0 / mse))


@register(STRATEGY, "multiview-diffusion-lora")
class MultiViewDiffusionLoraStrategy:
    """多视图扩散 LoRA（name="multiview-diffusion-lora"）。"""

    name = "multiview-diffusion-lora"

    def train(self, ctx: TrainContext) -> TrainArtifact:
        _hfp._report(ctx, "model", 5)
        return self._train_nef(ctx)

    # ---- 组合入口（拆分以满足 LLOC） ----
    def _train_nef(self, ctx: TrainContext) -> TrainArtifact:
        import torch  # noqa: PLC0415
        from diffusers import AutoencoderKL, DDPMScheduler, UNet2DConditionModel  # noqa: PLC0415
        from peft import LoraConfig, get_peft_model  # noqa: PLC0415
        from transformers import (  # noqa: PLC0415
            CLIPImageProcessor,
            CLIPTextModel,
            CLIPTokenizer,
            CLIPVisionModelWithProjection,
        )

        hyper = dict(getattr(ctx.spec, "hyperparams", None) or {})
        res = int(getattr(ctx.config, "image_size", 0) or 0) or 256
        clip_repo = str(hyper.get("clip_vision") or _DEFAULT_CLIP)
        prompt = str(hyper.get("prompt") or _DEFAULT_PROMPT)
        ctx.log(f"[MV] start objects={len(ctx.records)} res={res} model={ctx.base_src} clip={clip_repo}")

        vae = AutoencoderKL.from_pretrained(ctx.base_src, subfolder="vae")
        unet = UNet2DConditionModel.from_pretrained(ctx.base_src, subfolder="unet")
        tok = CLIPTokenizer.from_pretrained(ctx.base_src, subfolder="tokenizer")
        text_encoder = CLIPTextModel.from_pretrained(ctx.base_src, subfolder="text_encoder")
        sched = DDPMScheduler.from_pretrained(ctx.base_src, subfolder="scheduler")
        vision = CLIPVisionModelWithProjection.from_pretrained(clip_repo)
        vproc = CLIPImageProcessor.from_pretrained(clip_repo)
        cross_dim = int(unet.config.cross_attention_dim)
        proj = torch.nn.Linear(int(vision.config.projection_dim), cross_dim)
        unet = get_peft_model(unet, LoraConfig(
            r=ctx.config.lora.r, lora_alpha=ctx.config.lora.alpha,
            lora_dropout=ctx.config.lora.dropout, target_modules=list(_UNET_TARGETS)))
        for m in (vae, text_encoder, vision):
            m.requires_grad_(False)
        device = ctx.config.device
        for m in (vae, text_encoder, vision, unet, proj):
            m.to(device)
        _hfp._report(ctx, "lora", 10)

        with torch.no_grad():
            text_emb = text_encoder(tok([prompt], return_tensors="pt").input_ids.to(device))[0]
        params = [p for p in unet.parameters() if p.requires_grad] + list(proj.parameters())
        opt = torch.optim.AdamW(params, lr=float(ctx.config.lr))
        objects = ctx.records
        val = max(1, int(len(objects) * float(hyper.get("val_ratio", 0.2) or 0.2)))
        val_objs, train_objs = objects[:val], objects[val:] or objects
        self._restore(ctx, unet, proj)
        ctl = TrainControl.from_ctx(ctx, log=ctx.log)
        loss = self._loop(ctx, torch, unet, vae, vision, vproc, sched, proj, text_emb, opt,
                          train_objs, device, res, ctl)
        _hfp._report(ctx, "save", 85)
        metrics = {"objects": len(objects), "trainLoss": round(loss, 6)}
        ps = self._eval_psnr(ctx, torch, unet, vae, vision, vproc, sched, proj, text_emb, val_objs,
                             device, res)
        if ps is not None:
            metrics["psnr"] = round(ps, 4)
        if not ctx.main_process:
            _hfp._report(ctx, "cleanup", 99)
            return TrainArtifact(uri="", checksum="", size_bytes=0, files=[], metrics={})
        artifact = self._save(ctx, torch, unet, proj, metrics)
        ctx.log(f"[MV] done metrics={metrics}")
        return artifact

    def _load_rgb(self, path: str, res: int) -> Any:
        import numpy as np  # noqa: PLC0415
        from PIL import Image  # noqa: PLC0415

        img = Image.open(path).convert("RGB").resize((res, res))
        return np.asarray(img, dtype="float32") / 127.5 - 1.0

    def _image_token(self, torch: Any, vision: Any, vproc: Any, ref_arr: Any, proj: Any,
                     device: str) -> Any:
        from PIL import Image  # noqa: PLC0415
        import numpy as np  # noqa: PLC0415

        pil = Image.fromarray(((np.asarray(ref_arr) + 1.0) * 127.5).astype("uint8"))
        px = vproc(images=pil, return_tensors="pt").pixel_values.to(device)
        emb = vision(px).image_embeds
        return proj(emb).unsqueeze(1)          # [1,1,cross]

    def _restore(self, ctx: TrainContext, unet: Any, proj: Any) -> None:
        """从共享检查点目录恢复 UNet LoRA + 投影层。"""
        ckpt = getattr(ctx, "resume_dir", None)
        if not ckpt:
            return
        restore_peft(unet, ckpt)
        restore_state_dict(proj, Path(ckpt) / "projection.pt")

    def _checkpoint_writer(self, torch: Any, unet: Any, proj: Any) -> Any:
        """检查点写入器（UNet LoRA + 投影层）。"""
        def writer(ckpt_dir: Path) -> None:
            unet.save_pretrained(str(ckpt_dir))
            torch.save(proj.state_dict(), str(ckpt_dir / "projection.pt"))
        return writer

    def _loop(self, ctx: TrainContext, torch: Any, unet: Any, vae: Any, vision: Any, vproc: Any,
              sched: Any, proj: Any, text_emb: Any, opt: Any, objects: list[dict[str, Any]],
              device: str, res: int, ctl: TrainControl) -> float:
        import numpy as np  # noqa: PLC0415

        epochs = max(1, int(ctx.config.epochs))
        writer = self._checkpoint_writer(torch, unet, proj)
        last, step = 0.0, 0
        for epoch in range(epochs):
            unet.train()
            total, steps = 0.0, 0
            for obj in objects:
                views = obj["views"]
                ref = self._load_rgb(views[0], res)
                tgt = self._load_rgb(views[-1], res)
                tgt_t = torch.tensor(np.asarray(tgt)).permute(2, 0, 1)[None].to(device)
                with torch.no_grad():
                    lat = vae.encode(tgt_t).latent_dist.sample() * 0.18215
                    itok = self._image_token(torch, vision, vproc, ref, proj, device)
                cond = torch.cat([itok, text_emb.to(device)], dim=1)
                noise = torch.randn_like(lat)
                ts = torch.randint(0, sched.config.num_train_timesteps, (1,), device=device).long()
                noisy = sched.add_noise(lat, noise, ts)
                pred = unet(noisy, ts, encoder_hidden_states=cond).sample
                loss = torch.nn.functional.mse_loss(pred, noise)
                opt.zero_grad(set_to_none=True)
                loss.backward()
                opt.step()
                total += float(loss.detach().cpu())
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

    def _eval_psnr(self, ctx: TrainContext, torch: Any, unet: Any, vae: Any, vision: Any,
                   vproc: Any, sched: Any, proj: Any, text_emb: Any, objs: list[dict[str, Any]],
                   device: str, res: int) -> float | None:
        if not objs:
            return None
        import numpy as np  # noqa: PLC0415

        vals: list[float] = []
        unet.eval()
        with torch.no_grad():
            for obj in objs:
                views = obj["views"]
                ref = self._load_rgb(views[0], res)
                tgt = self._load_rgb(views[-1], res)
                tgt_t = torch.tensor(np.asarray(tgt)).permute(2, 0, 1)[None].to(device)
                lat = vae.encode(tgt_t).latent_dist.sample() * 0.18215
                itok = self._image_token(torch, vision, vproc, ref, proj, device)
                cond = torch.cat([itok, text_emb.to(device)], dim=1)
                noise = torch.randn_like(lat)
                ts = torch.randint(0, sched.config.num_train_timesteps, (1,), device=device).long()
                noisy = sched.add_noise(lat, noise, ts)
                eps = unet(noisy, ts, encoder_hidden_states=cond).sample
                x0 = (noisy - (1 - sched.alphas_cumprod[ts]).sqrt() * eps) / sched.alphas_cumprod[ts].sqrt()
                rec = vae.decode(x0 / 0.18215).sample
                rec = ((rec.clamp(-1, 1) + 1) / 2).squeeze(0).permute(1, 2, 0).cpu().numpy()
                vals.append(psnr(rec, (np.asarray(tgt) + 1) / 2))
        return float(np.mean(vals)) if vals else None

    def _save(self, ctx: TrainContext, torch: Any, unet: Any, proj: Any,
              metrics: dict[str, Any]) -> TrainArtifact:
        out_dir = ctx.work / "adapter"
        out_dir.mkdir(parents=True, exist_ok=True)
        unet.save_pretrained(str(out_dir))
        torch.save(proj.state_dict(), str(out_dir / "projection.pt"))
        (out_dir / "train_meta.json").write_text(
            json.dumps({"strategy": self.name, **metrics}, ensure_ascii=False), encoding="utf-8")
        files = sorted(p.relative_to(out_dir).as_posix() for p in out_dir.rglob("*") if p.is_file())
        _hfp._report(ctx, "upload", 92)
        artifact = _hfp._upload(ctx, out_dir, files)
        artifact.metrics.update({"modality": "multimodal", "task": "image-to-3d", **metrics})
        return artifact


register(STRATEGY, "multiview-diffusion-lora")(MultiViewDiffusionLoraStrategy())
