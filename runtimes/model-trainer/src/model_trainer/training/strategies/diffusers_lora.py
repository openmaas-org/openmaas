# AI-MaaS - AI Model as a Service Platform
# Copyright (c) 2026 清如许 <solomonxu@163.com>
# SPDX-License-Identifier: Apache-2.0

"""扩散模型 LoRA 微调策略（diffusers）：文本到图像（SD/SDXL 风格）。

- 冻结 VAE/TextEncoder，仅对 UNet 注入 LoRA 并训练（扩散 MSE 损失）；
- 数据集：图像 + 文本描述（复用 `multimodal` loader 的记录：image_path/text）；
- CPU 可跑小分辨率小步；常规训练建议 ROCm/GPU。E2E 待 ROCm。
"""

from __future__ import annotations

import logging
from pathlib import Path
from typing import Any

from model_trainer.training.checkpoint import restore_peft
from model_trainer.training.control import TrainControl
from model_trainer.metrics.report import MetricsReporter
from model_trainer.training.strategies import control_support
from model_trainer.config.registry import STRATEGY, register
from model_trainer.training.contracts import TrainContext
from model_trainer.training.strategies.hf_peft import HfPeftStrategy
from model_trainer.training.types import TrainArtifact

logger = logging.getLogger(__name__)

_hfp = HfPeftStrategy()

#: UNet 注意力层 LoRA 目标（SD/SDXL 通用）
UNET_TARGETS = ("to_q", "to_k", "to_v", "to_out.0")


@register(STRATEGY, "diffusers-lora")
class DiffusersLoraStrategy:
    """扩散 LoRA 微调（name="diffusers-lora"）。"""

    name = "diffusers-lora"

    def train(self, ctx: TrainContext) -> TrainArtifact:
        import torch  # noqa: PLC0415
        from diffusers import AutoencoderKL, DDPMScheduler, UNet2DConditionModel  # noqa: PLC0415
        from peft import LoraConfig, get_peft_model  # noqa: PLC0415
        from PIL import Image  # noqa: PLC0415

        _hfp._report(ctx, "model", 5)
        sdxl = self._is_sdxl(ctx)
        ctx.log(f"[DIFF] start samples={len(ctx.records)} model={ctx.base_src} sdxl={sdxl}")
        tokenizer = self._load_tokenizer(ctx, CLIP_tokenizer=True)
        text_encoder = self._load_text_encoder(ctx)
        tokenizer_2 = text_encoder_2 = None
        if sdxl:
            tokenizer_2 = self._load_tokenizer(ctx, subfolder="tokenizer_2")
            text_encoder_2 = self._load_text_encoder(ctx, subfolder="text_encoder_2", projection=True)
        vae = AutoencoderKL.from_pretrained(ctx.base_src, subfolder="vae")
        unet = UNet2DConditionModel.from_pretrained(ctx.base_src, subfolder="unet")
        scheduler = DDPMScheduler.from_pretrained(ctx.base_src, subfolder="scheduler")

        vae.requires_grad_(False)
        text_encoder.requires_grad_(False)
        unet.requires_grad_(False)
        if text_encoder_2 is not None:
            text_encoder_2.requires_grad_(False)
        #: 潜空间缩放：SD 为 0.18215，SDXL 为 0.13025
        scale = 0.13025 if sdxl else 0.18215
        lora = ctx.config.lora
        unet = get_peft_model(unet, LoraConfig(
            r=lora.r, lora_alpha=lora.alpha, lora_dropout=lora.dropout,
            target_modules=list(UNET_TARGETS)))
        resume = getattr(ctx, "resume_dir", None)
        if resume:
            restore_peft(unet, Path(resume))
            ctx.log(f"从检查点恢复训练：{resume}")
        unet.train()
        device = ctx.config.device
        vae.to(device)
        text_encoder.to(device)
        unet.to(device)
        if text_encoder_2 is not None:
            text_encoder_2.to(device)
        _hfp._report(ctx, "lora", 8)

        params = [p for p in unet.parameters() if p.requires_grad]
        optimizer = torch.optim.AdamW(params, lr=ctx.config.lr)
        state = control_support.load_state_for_ctx(ctx, optimizer=optimizer)
        epochs = max(1, int(ctx.config.epochs))
        res = int(getattr(ctx.config, "image_size", 0) or 0) or 512
        total = max(1, len(ctx.records) * epochs)
        _hfp._report(ctx, "train", 12)
        ctl = TrainControl.from_ctx(ctx, log=ctx.log)
        reporter = MetricsReporter(getattr(ctx, "progress", None), base=12, span=70)
        def writer(ckpt_dir: Any) -> None:
            control_support.save_state_for_ctx(
                ctx, ckpt_dir, optimizer=optimizer, step=step, epoch=epoch + 1,
                strategy=self.name, model_save=lambda d: unet.save_pretrained(str(d)))
        step, stopped = 0, False
        for epoch in range(epochs):
            for rec in ctx.records:
                if step < int(state.step or 0):
                    step += 1
                    continue
                loss = self._step(ctx, torch, unet, vae, text_encoder, tokenizer, scheduler,
                                  rec, device, res, Image, sdxl, tokenizer_2, text_encoder_2,
                                  scale)
                if loss is None:
                    step += 1
                    continue
                optimizer.zero_grad(set_to_none=True)
                loss.backward()
                optimizer.step()
                step += 1
                reporter.report(step, total, {"loss": float(loss.detach().cpu()), "epoch": epoch + 1})
                directives = ctl.tick(step=step, epoch=epoch + 1, optimizer=optimizer)
                if directives.save:
                    ctl.save(writer, step=step, epoch=epoch + 1, reason=directives.reason)
                if directives.stop:
                    stopped = True
                    break
            if stopped:
                break
        reporter.flush()
        _hfp._report(ctx, "save", 84)

        if not ctx.main_process:
            _hfp._report(ctx, "cleanup", 99)
            return TrainArtifact(uri="", checksum="", size_bytes=0, files=[], metrics={})

        adapter_dir = ctx.work / "adapter"
        unet.save_pretrained(str(adapter_dir))     # PEFT LoRA 权重
        self._write_meta(ctx, adapter_dir)
        files = sorted(p.relative_to(adapter_dir).as_posix()
                       for p in adapter_dir.rglob("*") if p.is_file())
        _hfp._report(ctx, "upload", 92)
        artifact = _hfp._upload(ctx, adapter_dir, files)
        artifact.metrics.update({"modality": "image", "task": "text-to-image",
                                 "trainSteps": step})
        ctx.log(f"[DIFF] done steps={step} files={files}")
        return artifact

    def _step(self, ctx: TrainContext, torch: Any, unet: Any, vae: Any, text_encoder: Any,
              tokenizer: Any, scheduler: Any, rec: dict[str, Any], device: str, res: int,
              Image: Any, sdxl: bool = False, tokenizer_2: Any = None,
              text_encoder_2: Any = None, scale: float = 0.18215) -> Any:
        path = rec.get("image_path")
        caption = rec.get("text") or rec.get("caption") or ""
        if not path or not Path(path).exists():
            logger.warning("[DIFF] skip missing image: %s", path)
            return None
        image = Image.open(path).convert("RGB").resize((res, res))
        import numpy as np  # noqa: PLC0415

        arr = torch.tensor(np.asarray(image, dtype="float32") / 127.5 - 1.0).permute(2, 0, 1)[None].to(device)
        with torch.no_grad():
            latents = vae.encode(arr).latent_dist.sample() * scale
            emb, added = self._encode_prompt(torch, tokenizer, text_encoder, tokenizer_2,
                                             text_encoder_2, caption, device, res, sdxl)
        noise = torch.randn_like(latents)
        timesteps = torch.randint(0, scheduler.config.num_train_timesteps, (latents.shape[0],),
                                  device=device).long()
        noisy = scheduler.add_noise(latents, noise, timesteps)
        pred = unet(noisy, timesteps, encoder_hidden_states=emb, added_cond_kwargs=added).sample
        return torch.nn.functional.mse_loss(pred, noise)

    def _encode_prompt(self, torch: Any, tokenizer: Any, text_encoder: Any, tokenizer_2: Any,
                       text_encoder_2: Any, caption: str, device: str, res: int,
                       sdxl: bool) -> tuple[Any, Any]:
        """编码提示词；SDXL 需拼接双文本编码器并附带 time_ids 条件。"""
        tokens = tokenizer(caption, padding="max_length", truncation=True,
                           max_length=tokenizer.model_max_length, return_tensors="pt").to(device)
        emb = text_encoder(tokens.input_ids)[0]
        if not sdxl:
            return emb, None
        tokens2 = tokenizer_2(caption, padding="max_length", truncation=True,
                              max_length=tokenizer_2.model_max_length, return_tensors="pt").to(device)
        out2 = text_encoder_2(tokens2.input_ids)
        emb = torch.cat([emb, out2.last_hidden_state], dim=-1)
        batch = emb.shape[0]
        time_ids = torch.tensor([[res, res, 0, 0, res, res]] * batch, device=device, dtype=emb.dtype)
        return emb, {"text_embeds": out2.text_embeds, "time_ids": time_ids}

    def _is_sdxl(self, ctx: TrainContext) -> bool:
        """解析基模管线类型：存在 text_encoder_2 子目录即视为 SDXL 系。"""
        import json  # noqa: PLC0415

        src = Path(ctx.base_src)
        if (src / "text_encoder_2").is_dir():
            return True
        idx = src / "model_index.json"
        try:
            cls = str(json.loads(idx.read_text(encoding="utf-8")).get("_class_name", ""))
        except (OSError, ValueError):
            return False
        return "XL" in cls.upper()

    def _load_tokenizer(self, ctx: TrainContext, CLIP_tokenizer: bool = False,
                        subfolder: str = "tokenizer") -> Any:
        from transformers import CLIPTokenizer  # noqa: PLC0415

        return CLIPTokenizer.from_pretrained(ctx.base_src, subfolder=subfolder)

    def _load_text_encoder(self, ctx: TrainContext, subfolder: str = "text_encoder",
                           projection: bool = False) -> Any:
        from transformers import CLIPTextModel, CLIPTextModelWithProjection  # noqa: PLC0415

        cls = CLIPTextModelWithProjection if projection else CLIPTextModel
        return cls.from_pretrained(ctx.base_src, subfolder=subfolder)

    def _write_meta(self, ctx: TrainContext, adapter_dir: Path) -> None:
        import json  # noqa: PLC0415

        (adapter_dir / "train_meta.json").write_text(
            json.dumps({"strategy": self.name, "samples": len(ctx.records),
                        "targets": list(UNET_TARGETS)}, ensure_ascii=False),
            encoding="utf-8")


register(STRATEGY, "diffusers-lora")(DiffusersLoraStrategy())
