# AI-MaaS - AI Model as a Service Platform
# Copyright (c) 2026 清如许 <solomonxu@163.com>
# SPDX-License-Identifier: Apache-2.0

"""Diffusers SDXL 单引擎实现（惰性导入 torch/diffusers）。

Step 2 约束：
- 单 worker 只加载一个 base engine；
- 同一时刻只执行一个任务；
- LoRA 按任务挂载/卸载，不做常驻驱逐；
- 输出先返回内存 PNG，MinIO 直传在 Step 4 接入。
"""

from __future__ import annotations

import gc
import json
import logging
import os
import time
from collections.abc import Callable
from dataclasses import dataclass
from io import BytesIO
from pathlib import Path
from typing import Any, Protocol

from maas_runtime.device import resolve_device
from maas_runtime.protocol import ImageGenCapabilities

logger = logging.getLogger(__name__)

_SCHEDULERS = ("euler", "euler-a", "dpmpp-2m-karras", "ddim")


class EngineUnavailable(RuntimeError):
    """引擎依赖缺失或不可用。"""


class EngineOOM(RuntimeError):
    """显存不足（tiled VAE 后仍失败）。"""


class EngineHostOOM(EngineOOM):
    """主机或容器 cgroup 内存不足；不等同于 GPU 显存 OOM。"""


@dataclass(frozen=True)
class GenerationRequest:
    """单次生成参数。"""

    prompt: str
    negative_prompt: str | None
    width: int
    height: int
    steps: int
    cfg: float
    seed: int | None
    scheduler: str
    condition_image: Any | None = None


@dataclass(frozen=True)
class GenerationResult:
    """单次生成结果（内存 PNG）。"""

    data: bytes
    width: int
    height: int
    seed: int
    inference_ms: int
    tiled_vae: bool


@dataclass(frozen=True)
class GenerationHooks:
    """生成过程回调：每步进度、中间快照与取消检查。"""

    on_step: Callable[[int, int, int], None] | None = None
    snapshot_steps: set[int] | None = None
    on_snapshot: Callable[[int, int, bytes, int, int], None] | None = None
    cancel_check: Callable[[], bool] | None = None
    yield_gate: Callable[[], None] | None = None


class ImageEngine(Protocol):
    """引擎契约：handler 只依赖本协议。"""

    @property
    def ready(self) -> bool: ...

    @property
    def schedulers(self) -> tuple[str, ...]: ...

    @property
    def supports_condition(self) -> bool: ...

    def load(self, base_path: str | Path) -> None: ...

    def load_quantized_transformer(self, path: str | Path,
                                   source_uri: str | None = None) -> None:
        """登记 Qwen fp8/int8 单文件 transformer；真正加载在 staged 去噪阶段。"""
        if self._family != "qwen-image":
            raise EngineUnavailable("quantized transformer only supported for Qwen")
        if not self._staged_qwen:
            raise EngineUnavailable("quantized transformer requires staged Qwen mode")
        self._quantized_transformer_path = Path(path)
        self._quantized_transformer_uri = source_uri

    def load_lora(self, adapter_path: str | Path) -> None: ...

    def unload_lora(self) -> None: ...

    def generate(self, request: GenerationRequest,
                 hooks: GenerationHooks | None = None) -> GenerationResult: ...

    def unload(self) -> None: ...


class DryRunEngine:
    """无依赖引擎：用于 CI、CPU 环境与协议联调。"""

    _PNG = bytes.fromhex(
        "89504e470d0a1a0a0000000d49484452000000010000000108060000001f15c4"
        "890000000d4944415478da63f8cfc0000003010100c9fe92ef0000000049454e"
        "44ae426082")

    def __init__(self) -> None:
        self._loaded = False
        self._lora = False

    @property
    def ready(self) -> bool:
        return self._loaded

    @property
    def schedulers(self) -> tuple[str, ...]:
        return _SCHEDULERS

    @property
    def supports_condition(self) -> bool:
        """dry-run 不提供真实条件生成。"""
        return False

    def load(self, base_path: str | Path) -> None:
        logger.info("[IMAGEGEN ENGINE] dry-run load base=%s", base_path)
        self._loaded = True

    def load_lora(self, adapter_path: str | Path) -> None:
        logger.info("[IMAGEGEN ENGINE] dry-run load lora=%s", adapter_path)
        if not self._loaded:
            raise EngineUnavailable("base not loaded")
        self._lora = True

    def unload_lora(self) -> None:
        self._lora = False

    def generate(self, request: GenerationRequest,
                 hooks: GenerationHooks | None = None) -> GenerationResult:
        if not self._loaded:
            raise EngineUnavailable("base not loaded")
        started = time.perf_counter()
        seed = request.seed if request.seed is not None else 0
        if hooks is not None:
            for step in range(1, max(1, request.steps) + 1):
                if hooks.on_step is not None:
                    hooks.on_step(step, max(1, request.steps),
                                  int((time.perf_counter() - started) * 1000))
                if (hooks.on_snapshot is not None and hooks.snapshot_steps
                        and step in hooks.snapshot_steps):
                    hooks.on_snapshot(step, max(1, request.steps), self._PNG,
                                      request.width, request.height)
        return GenerationResult(
            data=self._PNG, width=request.width, height=request.height, seed=seed,
            inference_ms=int((time.perf_counter() - started) * 1000), tiled_vae=False)

    def unload(self) -> None:
        self._loaded = False
        self._lora = False


class DiffusersEngine:
    """Diffusers StableDiffusionXLPipeline 单引擎。"""

    def __init__(self, device: str = "auto", dtype: str = "auto",
                 local_files_only: bool = True, staged_qwen: bool = False,
                 staged_z_image: bool = False, qwen_cpu_offload: bool = False,
                 condition_area: int = 512) -> None:
        self._device_pref = device
        self._dtype_pref = dtype
        self._local_files_only = local_files_only
        self._pipe: Any = None
        self._torch: Any = None
        self._device = "cpu"
        self._lora = False
        self._tiled_vae = False
        self._family = "sdxl"
        self._staged_qwen = bool(staged_qwen)
        self._staged_z_image = bool(staged_z_image)
        self._qwen_cpu_offload = bool(qwen_cpu_offload)
        self._condition_area = max(512, min(2048, int(condition_area)))
        self._base_path: Path | None = None
        self._quantized_transformer_path: Path | None = None
        self._quantized_transformer_uri: str | None = None
        self._adapter: Any = None

    @property
    def model_family(self) -> str:
        return self._family

    @property
    def ready(self) -> bool:
        return self._pipe is not None

    @property
    def schedulers(self) -> tuple[str, ...]:
        return _SCHEDULERS

    @property
    def supports_condition(self) -> bool:
        """Qwen 全量/staged 模式均支持单图条件。"""
        return True

    def load(self, base_path: str | Path) -> None:
        try:
            import torch  # noqa: PLC0415
            import diffusers  # noqa: F401,PLC0415
        except Exception as ex:  # noqa: BLE001
            raise EngineUnavailable("torch/diffusers not installed") from ex
        self._torch = torch
        self._device = resolve_device(self._device_pref)
        if self._device == "dry-run":
            self._device = "cpu"
        self.unload()
        self._base_path = Path(base_path)
        from imagegen_worker.families import adapter_for  # noqa: PLC0415
        self._adapter = adapter_for(self, base_path)
        self._adapter.load(base_path)

    def _load_qwen(self, base_path: str | Path) -> None:
        """Qwen-Image 全量或 staged 加载。"""
        self._family = "qwen-image"
        logger.info("[IMAGEGEN ENGINE] load qwen base=%s device=%s dtype=%s staged=%s",
                    base_path, self._device, self._torch.bfloat16, self._staged_qwen)
        if self._staged_qwen:
            self._load_staged_qwen(self._torch)
            return
        from diffusers import QwenImage21Pipeline  # noqa: PLC0415
        self._pipe = QwenImage21Pipeline.from_pretrained(
            str(base_path), torch_dtype=self._torch.bfloat16,
            low_cpu_mem_usage=True, local_files_only=self._local_files_only)
        self._pipe.set_progress_bar_config(disable=True)
        if self._qwen_cpu_offload:
            self._pipe.enable_model_cpu_offload()
        else:
            self._pipe.to(self._device)

    def _load_sdxl(self, base_path: str | Path) -> None:
        """SDXL 单文件/目录加载。"""
        from diffusers import StableDiffusionXLPipeline  # noqa: PLC0415
        self._family = "sdxl"
        dtype = self._resolve_dtype(self._torch)
        single = single_safetensors(base_path)
        logger.info("[IMAGEGEN ENGINE] load base=%s single=%s device=%s dtype=%s",
                    base_path, single is not None, self._device, dtype)
        if single is not None:
            config = single.parent if (single.parent / "model_index.json").is_file() else None
            self._pipe = StableDiffusionXLPipeline.from_single_file(
                str(single), torch_dtype=dtype, config=str(config) if config else None,
                local_files_only=self._local_files_only)
        else:
            variant = component_variant(base_path)
            self._pipe = StableDiffusionXLPipeline.from_pretrained(
                str(base_path), torch_dtype=dtype, use_safetensors=True,
                variant=variant, low_cpu_mem_usage=True,
                local_files_only=self._local_files_only)
        self._pipe.set_progress_bar_config(disable=True)
        self._pipe.to(self._device)

    def _load_z_image(self, base_path: str | Path) -> None:
        """Z-Image 全量或 staged 加载。"""
        self._family = "z-image"
        if self._staged_z_image:
            self._load_staged_z_image()
            return
        self._load_generic_diffusers(base_path)

    def _load_staged_z_image(self) -> None:
        """Z-Image：VAE + tokenizer 常驻，text_encoder/transformer 按需加载。"""
        from diffusers import AutoencoderKL, ZImagePipeline  # noqa: PLC0415
        assert self._base_path is not None
        vae = AutoencoderKL.from_pretrained(
            str(self._base_path), subfolder="vae", torch_dtype=self._torch.bfloat16,
            low_cpu_mem_usage=True, local_files_only=self._local_files_only)
        vae.enable_tiling()
        vae.to(self._device)
        self._pipe = ZImagePipeline.from_pretrained(
            str(self._base_path), text_encoder=None, transformer=None, vae=vae,
            torch_dtype=self._torch.bfloat16, low_cpu_mem_usage=True,
            local_files_only=self._local_files_only)
        self._pipe.set_progress_bar_config(disable=True)

    def _load_staged_z_text_encoder(self) -> Any:
        from transformers import Qwen3Model  # noqa: PLC0415
        assert self._base_path is not None
        encoder = Qwen3Model.from_pretrained(
            str(self._base_path), subfolder="text_encoder",
            torch_dtype=self._torch.bfloat16, low_cpu_mem_usage=True,
            local_files_only=self._local_files_only)
        return encoder.to(self._device)

    def _load_staged_z_transformer(self) -> Any:
        from diffusers import ZImageTransformer2DModel  # noqa: PLC0415
        assert self._base_path is not None
        transformer = ZImageTransformer2DModel.from_pretrained(
            str(self._base_path), subfolder="transformer",
            torch_dtype=self._torch.bfloat16, low_cpu_mem_usage=True,
            local_files_only=self._local_files_only)
        return transformer.to(self._device)

    def _generate_staged_z(self, request: GenerationRequest,
                          hooks: GenerationHooks | None = None) -> GenerationResult:
        """Z-Image 编码 → 去噪 → 解码，组件间释放。"""
        pipe = self._pipe
        torch = self._torch
        if pipe is None or torch is None:
            raise EngineUnavailable("base not loaded")
        started = time.perf_counter()
        seed = request.seed if request.seed is not None and request.seed >= 0 else int.from_bytes(
            os.urandom(4), "big") & 0x7FFFFFFF
        generator = torch.Generator(
            device=self._device if self._device != "cpu" else "cpu").manual_seed(seed)
        total_steps = max(1, request.steps)
        snapshot_steps = set(hooks.snapshot_steps or ()) if hooks is not None else set()
        encoder = None
        transformer = None
        try:
            encoder = self._load_staged_z_text_encoder()
            pipe.text_encoder = encoder
            # ZImage 的 do_classifier_free_guidance 条件是 guidance_scale > 0，
            # 因此即使 cfg=1.0 也必须编码空 negative，保证 batch 对齐。
            do_cfg = request.cfg > 0
            positive, negative = pipe.encode_prompt(
                prompt=request.prompt, negative_prompt=request.negative_prompt,
                do_classifier_free_guidance=do_cfg, device=self._device)
            encoder = None
            self._release_staged_component("text_encoder")

            transformer = self._load_staged_z_transformer()
            pipe.transformer = transformer

            def step_callback(_pipe: Any, index: int, _timestep: Any,
                              callback_kwargs: dict[str, Any]) -> dict[str, Any]:
                step = index + 1
                if hooks is not None and hooks.cancel_check is not None and hooks.cancel_check():
                    _pipe._interrupt = True
                    return callback_kwargs
                if hooks is not None and hooks.on_step is not None:
                    hooks.on_step(step, total_steps,
                                  int((time.perf_counter() - started) * 1000))
                if (hooks is not None and hooks.on_snapshot is not None
                        and step in snapshot_steps and "latents" in callback_kwargs):
                    try:
                        png = self._decode_snapshot(
                            callback_kwargs["latents"], request.width, request.height)
                        hooks.on_snapshot(step, total_steps, png,
                                          request.width, request.height)
                    except Exception:  # noqa: BLE001
                        logger.warning("[IMAGEGEN ENGINE] z staged snapshot failed step=%s",
                                       step, exc_info=True)
                return callback_kwargs

            output = pipe(
                prompt_embeds=positive,
                negative_prompt_embeds=negative if do_cfg else [],
                height=request.height, width=request.width,
                num_inference_steps=request.steps, guidance_scale=request.cfg,
                generator=generator, output_type="latent", return_dict=False,
                callback_on_step_end=step_callback,
                callback_on_step_end_tensor_inputs=["latents"])
            latents = output[0]
            self._release_staged_component("transformer")
            transformer = None
            if hooks is not None and hooks.cancel_check is not None and hooks.cancel_check():
                return GenerationResult(data=b"", width=request.width, height=request.height,
                                        seed=seed, inference_ms=0, tiled_vae=True)
            with torch.no_grad():
                latents = latents.to(pipe.vae.dtype)
                latents = (latents / pipe.vae.config.scaling_factor) + pipe.vae.config.shift_factor
                image = pipe.vae.decode(latents, return_dict=False)[0]
                image = pipe.image_processor.postprocess(image, output_type="pil")[0]
            buffer = BytesIO()
            image.save(buffer, format="PNG")
            return GenerationResult(
                data=buffer.getvalue(), width=image.width, height=image.height,
                seed=seed, inference_ms=int((time.perf_counter() - started) * 1000),
                tiled_vae=True)
        finally:
            if encoder is not None:
                self._release_staged_component("text_encoder")
            if transformer is not None:
                self._release_staged_component("transformer")

    def _load_generic_diffusers(self, base_path: str | Path) -> None:
        """未知 diffusers pipeline 的保守加载：按 model_index 类名动态解析。"""
        import diffusers  # noqa: PLC0415
        name = pipeline_class(base_path)
        cls = getattr(diffusers, name, None) if name else None
        if cls is None:
            raise EngineUnavailable(f"diffusers pipeline not available: {name}")
        self._pipe = cls.from_pretrained(
            str(base_path), torch_dtype=self._resolve_dtype(self._torch),
            low_cpu_mem_usage=True, local_files_only=self._local_files_only)
        self._pipe.set_progress_bar_config(disable=True)
        self._pipe.to(self._device)

    def load_quantized_transformer(self, path: str | Path,
                                   source_uri: str | None = None) -> None:
        """登记 Qwen fp8/int8 单文件 transformer；真正加载在 staged 去噪阶段。"""
        if self._family != "qwen-image":
            raise EngineUnavailable("quantized transformer only supported for Qwen")
        if not self._staged_qwen:
            raise EngineUnavailable("quantized transformer requires staged Qwen mode")
        self._quantized_transformer_path = Path(path)
        self._quantized_transformer_uri = source_uri

    def load_lora(self, adapter_path: str | Path) -> None:
        if self._pipe is None:
            raise EngineUnavailable("base not loaded")
        self.unload_lora()
        logger.info("[IMAGEGEN ENGINE] attach lora=%s", adapter_path)
        self._pipe.load_lora_weights(str(adapter_path), adapter_name="task")
        self._lora = True

    def unload_lora(self) -> None:
        if self._pipe is not None and self._lora:
            try:
                self._pipe.unload_lora_weights()
            except Exception:  # noqa: BLE001 - 无 LoRA/实现差异不应中断任务清理
                logger.warning("[IMAGEGEN ENGINE] unload lora failed", exc_info=True)
        self._lora = False

    def generate(self, request: GenerationRequest,
                 hooks: GenerationHooks | None = None) -> GenerationResult:
        if self._adapter is None:
            raise EngineUnavailable("base not loaded")
        if request.condition_image is not None and self.model_family != "qwen-image":
            raise EngineUnavailable("condition image is only supported by Qwen-Image 2.1")
        return self._adapter.generate(request, hooks)

    def _generate_standard(self, request: GenerationRequest,
                           hooks: GenerationHooks | None = None) -> GenerationResult:
        if self._pipe is None or self._torch is None:
            raise EngineUnavailable("base not loaded")
        if self._staged_qwen and self._family == "qwen-image":
            return self._generate_staged_qwen(request, hooks)
        if self._family == "sdxl":
            self._set_scheduler(request.scheduler)
        seed = request.seed if request.seed is not None and request.seed >= 0 else int.from_bytes(
            os.urandom(4), "big") & 0x7FFFFFFF
        generator = self._torch.Generator(
            device=self._device if self._device != "cpu" else "cpu").manual_seed(seed)
        started = time.perf_counter()
        total_steps = max(1, request.steps)
        snapshot_steps = set(hooks.snapshot_steps or ()) if hooks is not None else set()

        def step_callback(_pipe: Any, index: int, _timestep: Any,
                          callback_kwargs: dict[str, Any]) -> dict[str, Any]:
            step = index + 1
            elapsed_ms = int((time.perf_counter() - started) * 1000)
            if hooks is not None and hooks.cancel_check is not None and hooks.cancel_check():
                # diffusers 在 callback 后检查 _interrupt；置位后停止后续采样步。
                _pipe._interrupt = True
                return callback_kwargs
            if hooks is not None and hooks.yield_gate is not None:
                hooks.yield_gate()
            if hooks is not None and hooks.on_step is not None:
                hooks.on_step(step, total_steps, elapsed_ms)
            if (hooks is not None and hooks.on_snapshot is not None
                    and step in snapshot_steps and "latents" in callback_kwargs):
                try:
                    png = self._decode_snapshot(
                        callback_kwargs["latents"], request.width, request.height)
                    hooks.on_snapshot(step, total_steps, png, request.width, request.height)
                except Exception:  # noqa: BLE001 - 快照失败不得影响主生成
                    logger.warning("[IMAGEGEN ENGINE] snapshot decode failed step=%s",
                                   step, exc_info=True)
            return callback_kwargs

        def invoke() -> Any:
            if self._family == "qwen-image":
                kwargs = {}
                if request.condition_image is not None:
                    kwargs["image"] = [request.condition_image]
                return self._pipe(
                    prompt=request.prompt, negative_prompt=request.negative_prompt,
                    width=request.width, height=request.height,
                    num_inference_steps=request.steps, true_cfg_scale=request.cfg,
                    generator=generator, callback_on_step_end=step_callback,
                    callback_on_step_end_tensor_inputs=["latents"], **kwargs).images[0]
            return self._pipe(
                prompt=request.prompt, negative_prompt=request.negative_prompt,
                width=request.width, height=request.height,
                num_inference_steps=request.steps, guidance_scale=request.cfg,
                generator=generator, callback_on_step_end=step_callback,
                callback_on_step_end_tensor_inputs=["latents"]).images[0]

        try:
            image = invoke()
        except Exception as ex:  # noqa: BLE001
            if not self._is_oom(ex) or self._tiled_vae:
                if self._is_oom(ex):
                    raise EngineOOM("GPU out of memory after tiled VAE") from ex
                raise
            logger.warning("[IMAGEGEN ENGINE] OOM; retry with tiled VAE", exc_info=True)
            self._pipe.enable_vae_tiling()
            self._tiled_vae = True
            try:
                image = invoke()
            except Exception as retry_ex:  # noqa: BLE001
                if self._is_oom(retry_ex):
                    raise EngineOOM("GPU out of memory after tiled VAE") from retry_ex
                raise
        elapsed_ms = int((time.perf_counter() - started) * 1000)
        buffer = BytesIO()
        image.save(buffer, format="PNG")
        return GenerationResult(data=buffer.getvalue(), width=image.width,
                                height=image.height, seed=seed,
                                inference_ms=elapsed_ms, tiled_vae=self._tiled_vae)

    def _decode_snapshot(self, latents: Any, width: int, height: int) -> bytes:
        """把当前采样 latents 解码为 PNG；不修改主生成状态。"""
        if self._pipe is None or self._torch is None:
            raise EngineUnavailable("base not loaded")
        with self._torch.no_grad():
            value = latents.detach()
            vae = self._pipe.vae
            original_dtype = vae.dtype
            needs_upcasting = (original_dtype == self._torch.float16
                               and bool(getattr(vae.config, "force_upcast", False)))
            try:
                if needs_upcasting:
                    vae.to(dtype=self._torch.float32)
                    value = value.to(dtype=self._torch.float32)
                if self._family == "qwen-image":
                    value = self._pipe._unpack_latents(  # noqa: SLF001 - diffusers 内部格式
                        value, height, width, self._pipe.vae_scale_factor)
                    value = value.to(vae.dtype)
                    mean = self._torch.tensor(vae.config.latents_mean).view(
                        1, vae.config.z_dim, 1, 1, 1).to(value.device, value.dtype)
                    std = self._torch.tensor(vae.config.latents_std).view(
                        1, vae.config.z_dim, 1, 1, 1).to(value.device, value.dtype)
                    value = value * std + mean
                    decoded = vae.decode(value, return_dict=False)[0][:, :, 0]
                elif self._family == "z-image":
                    value = value.to(vae.dtype)
                    value = (value / vae.config.scaling_factor) + vae.config.shift_factor
                    decoded = vae.decode(value, return_dict=False)[0]
                else:
                    value = value.to(vae.dtype)
                    if (getattr(vae.config, "latents_mean", None) is not None
                            and getattr(vae.config, "latents_std", None) is not None):
                        mean = self._torch.tensor(vae.config.latents_mean).view(
                            1, 4, 1, 1).to(value.device, value.dtype)
                        std = self._torch.tensor(vae.config.latents_std).view(
                            1, 4, 1, 1).to(value.device, value.dtype)
                        value = value * std / vae.config.scaling_factor + mean
                    else:
                        value = value / vae.config.scaling_factor
                    decoded = vae.decode(value, return_dict=False)[0]
                image = self._pipe.image_processor.postprocess(
                    decoded, output_type="pil")[0]
                buffer = BytesIO()
                image.save(buffer, format="PNG")
                return buffer.getvalue()
            finally:
                if needs_upcasting:
                    vae.to(dtype=original_dtype)

    def unload(self) -> None:
        before = None
        if self._torch is not None:
            try:
                if self._torch.cuda.is_available():
                    before = self._torch.cuda.mem_get_info()
            except Exception:  # noqa: BLE001
                before = None
        if self._pipe is not None:
            self._pipe = None
        self._base_path = None
        self._adapter = None
        self._quantized_transformer_path = None
        self._quantized_transformer_uri = None
        self._lora = False
        self._tiled_vae = False
        # 必须先回收循环引用，再 empty_cache；否则已分配块仍被引用，
        # empty_cache 只能释放缓存池，显存无法真正归还给操作系统。
        gc.collect()
        if self._torch is not None:
            try:
                if self._torch.cuda.is_available():
                    self._torch.cuda.synchronize()
                    self._torch.cuda.empty_cache()
                    gc.collect()
                    self._torch.cuda.empty_cache()
                    self._torch.cuda.ipc_collect()
                    after = self._torch.cuda.mem_get_info()
                    logger.info("[IMAGEGEN UNLOAD] freeBefore=%s freeAfter=%s allocated=%s reserved=%s",
                                round(before[0] / 1024**3, 2) if before else None,
                                round(after[0] / 1024**3, 2),
                                round(self._torch.cuda.memory_allocated() / 1024**3, 2),
                                round(self._torch.cuda.memory_reserved() / 1024**3, 2))
            except Exception:  # noqa: BLE001 - 清理失败不影响进程
                pass
        _release_host_memory(self._torch)

    def _load_staged_qwen(self, torch: Any) -> None:
        """只加载 VAE + pipeline 外壳；text_encoder/transformer 按需加载。"""
        from diffusers import (  # noqa: PLC0415
            AutoencoderKLQwenImage21,
            QwenImage21Pipeline,
        )
        assert self._base_path is not None
        vae = AutoencoderKLQwenImage21.from_pretrained(
            str(self._base_path), subfolder="vae", torch_dtype=torch.bfloat16,
            low_cpu_mem_usage=True, local_files_only=self._local_files_only)
        vae.enable_tiling()
        vae.to(self._device)
        self._pipe = QwenImage21Pipeline.from_pretrained(
            str(self._base_path), text_encoder=None, transformer=None, vae=vae,
            torch_dtype=torch.bfloat16, low_cpu_mem_usage=True,
            local_files_only=self._local_files_only)
        self._pipe.set_progress_bar_config(disable=True)

    def _load_staged_text_encoder(self) -> Any:
        from transformers import Qwen3VLForConditionalGeneration  # noqa: PLC0415
        assert self._base_path is not None and self._torch is not None
        encoder = Qwen3VLForConditionalGeneration.from_pretrained(
            str(self._base_path), subfolder="text_encoder",
            torch_dtype=self._torch.bfloat16, low_cpu_mem_usage=True,
            local_files_only=self._local_files_only)
        return encoder.to(self._device)

    def _load_staged_transformer(self) -> Any:
        from diffusers import QwenImage21Transformer2DModel  # noqa: PLC0415
        assert self._base_path is not None and self._torch is not None
        if self._quantized_transformer_path is not None:
            logger.info("[IMAGEGEN ENGINE] load quantized transformer path=%s",
                        self._quantized_transformer_path)
            transformer = self._load_qwen_fp8_transformer(
                QwenImage21Transformer2DModel, self._quantized_transformer_path,
                self._quantized_transformer_uri)
        else:
            transformer = QwenImage21Transformer2DModel.from_pretrained(
                str(self._base_path), subfolder="transformer",
                torch_dtype=self._torch.bfloat16, low_cpu_mem_usage=True,
                local_files_only=self._local_files_only)
        return transformer.to(self._device)

    def _load_qwen_fp8_transformer(self, model_class: Any, path: Path,
                                   source_uri: str | None = None) -> Any:
        """按 tensor 逐个反量化 fp8 transformer，避免一次性复制整份 state dict。"""
        from safetensors import safe_open  # noqa: PLC0415
        import json  # noqa: PLC0415

        if path.is_dir():
            candidates = sorted(path.glob("*.safetensors"))
            if len(candidates) != 1:
                raise EngineUnavailable("quantized cache must contain one safetensors file")
            path = candidates[0]
        name = (source_uri or path.name).lower()
        if "fp8_e4m3fn" not in name:
            raise EngineUnavailable("only fp8_e4m3fn quantized transformer is supported")
        assert self._base_path is not None
        config_path = self._base_path / "transformer" / "config.json"
        config = json.loads(config_path.read_text(encoding="utf-8"))
        model = model_class.from_config(config).to(dtype=self._torch.bfloat16)
        loaded = 0
        with safe_open(str(path), framework="pt", device="cpu") as handle:
            keys = set(handle.keys())
            for key, target in model.state_dict(keep_vars=True).items():
                if key not in keys:
                    continue
                tensor = handle.get_tensor(key)
                scale_key = key + "_scale"
                if scale_key in keys:
                    scale = handle.get_tensor(scale_key).to(self._torch.float32)
                    tensor = (tensor.to(self._torch.float32) * scale).to(
                        self._torch.bfloat16)
                elif tensor.is_floating_point():
                    tensor = tensor.to(self._torch.bfloat16)
                with self._torch.no_grad():
                    target.data = tensor.to(device=target.device, dtype=target.dtype)
                loaded += 1
        logger.info("[IMAGEGEN ENGINE] fp8 transformer loaded tensors=%s", loaded)
        return model.to(self._device)

    def _release_staged_component(self, name: str) -> None:
        """释放 pip 组件并尽量归还 ROCm/CUDA 缓存。"""
        if self._pipe is not None:
            setattr(self._pipe, name, None)
        gc.collect()
        if self._torch is not None:
            try:
                if self._torch.cuda.is_available():
                    self._torch.cuda.synchronize()
                    self._torch.cuda.empty_cache()
                    self._torch.cuda.ipc_collect()
            except Exception:  # noqa: BLE001
                pass

    def _prepare_staged_condition(self, pipe: Any, image: Any) -> tuple[Any, Any, tuple[int, int]]:
        """按原生 Qwen 2.1 规则把条件图缩放到 1024² 面积，供 text encoder 和 VAE 共用。"""
        import math  # noqa: PLC0415
        if image is None or not hasattr(image, "size"):
            raise EngineUnavailable("condition image is invalid")
        img = image if image.mode == "RGBA" else image.convert("RGBA")
        ratio = img.size[0] / max(1, img.size[1])
        # POC：staged 的 Qwen3-VL 视觉 token 会显著放大显存占用；先用 512² 面积，
        # 避免 text encoder 在 64 GiB GPU 上 OOM。非 staged 路径仍保持原生 1024²。
        area = self._condition_area * self._condition_area
        width = max(32, round(math.sqrt(area * ratio) / 32) * 32)
        height = max(32, round((width / ratio) / 32) * 32)
        input_image = pipe.image_processor.resize(img, width=width, height=height)
        vae_image = pipe.image_processor.preprocess(
            img, width=width, height=height).unsqueeze(2)
        return input_image, vae_image, (width, height)

    def _staged_condition_shapes(self, pipe: Any, input_size: tuple[int, int],
                                 request: GenerationRequest) -> list[list[tuple[int, int, int]]]:
        """构造 Qwen transformer 的联合序列形状：条件图在前、目标图在后。"""
        scale = pipe.vae_scale_factor
        width, height = input_size
        return [[(1, height // scale, width // scale),
                 (1, request.height // scale, request.width // scale)]]

    def _append_staged_target_mask(self, torch: Any, mask: Any, latents: Any) -> Any:
        """给 text/image mask 追加目标 latent 槽位；与原生 pipeline 的 2x2 规则一致。"""
        if mask is None:
            raise EngineUnavailable("condition image did not produce an image mask")
        return torch.cat([mask, mask.new_ones(mask.shape[0], latents.shape[1] // 4)], dim=1)

    def _staged_qwen_timesteps(self, pipe: Any, latents: Any, request: GenerationRequest
                               ) -> tuple[Any, int]:
        """复用原生 Qwen 2.1 的 sigma 与 shift 规则。"""
        import numpy as np  # noqa: PLC0415
        from diffusers.pipelines.qwenimage21.pipeline_qwenimage21 import (  # noqa: PLC0415
            calculate_shift,
            retrieve_timesteps,
        )
        sigmas = pipe.config.sample_sigmas
        if sigmas is None:
            sigmas = np.linspace(1.0, 1 / max(1, request.steps), max(1, request.steps))
        scheduler_config = pipe.scheduler.config
        mu = calculate_shift(
            latents.shape[1],
            scheduler_config.get("base_image_seq_len", 256),
            scheduler_config.get("max_image_seq_len", 4096),
            scheduler_config.get("base_shift", 0.5),
            scheduler_config.get("max_shift", 1.15))
        return retrieve_timesteps(pipe.scheduler, request.steps, self._device,
                                  sigmas=sigmas, mu=mu)

    def _report_staged_qwen_step(self, request: GenerationRequest,
                                 hooks: GenerationHooks | None, started: float,
                                 step: int, total_steps: int, latents: Any) -> None:
        """上报阶段进度，并复用现有快照解码逻辑。"""
        if hooks is not None and hooks.on_step is not None:
            hooks.on_step(step, total_steps,
                          int((time.perf_counter() - started) * 1000))
        if (hooks is None or hooks.on_snapshot is None
                or step not in set(hooks.snapshot_steps or ())):
            return
        try:
            png = self._decode_snapshot(latents, request.width, request.height)
            hooks.on_snapshot(step, total_steps, png, request.width, request.height)
        except Exception:  # noqa: BLE001 - 快照失败不影响主生成
            logger.warning("[IMAGEGEN ENGINE] staged condition snapshot failed step=%s",
                           step, exc_info=True)

    def _denoise_staged_qwen_condition(self, request: GenerationRequest,
                                       latents: Any, condition_latents: Any,
                                       prompt_embeds: Any, prompt_mask: Any,
                                       image_mask: Any, neg_embeds: Any,
                                       neg_mask: Any, neg_image_mask: Any,
                                       img_shapes: Any, generator: Any,
                                       hooks: GenerationHooks | None, started: float,
                                       do_cfg: bool) -> tuple[Any, bool]:
        """在 transformer 已加载时执行 Qwen 2.1 条件去噪。"""
        from diffusers.models.transformers.transformer_qwenimage21 import (  # noqa: PLC0415
            QwenImage21KVCache,
        )
        pipe = self._pipe
        torch = self._torch
        transformer = pipe.transformer
        image_mask = self._append_staged_target_mask(torch, image_mask, latents)
        if do_cfg:
            neg_image_mask = self._append_staged_target_mask(torch, neg_image_mask, latents)
        timesteps, total_steps = self._staged_qwen_timesteps(pipe, latents, request)
        cache_enabled = bool(getattr(transformer.config, "causal_condition", False))
        num_blocks = len(transformer.transformer_blocks)
        cond_cache = QwenImage21KVCache(num_blocks) if cache_enabled else None
        neg_cache = (QwenImage21KVCache(num_blocks) if cache_enabled and do_cfg else None)
        pipe.scheduler.set_begin_index(0)
        cancelled = False
        with pipe.progress_bar(total=total_steps) as progress_bar:
            for index, timestep_value in enumerate(timesteps):
                if hooks is not None and hooks.yield_gate is not None:
                    hooks.yield_gate()
                if hooks is not None and hooks.cancel_check is not None and hooks.cancel_check():
                    cancelled = True
                    break
                kv_mode = ("extract" if cache_enabled and index == 0
                           else ("cached" if cache_enabled else None))
                latent_input = torch.cat([condition_latents, latents], dim=1)
                timestep = timestep_value.expand(latents.shape[0]).to(latents.dtype)
                with torch.no_grad(), transformer.cache_context("cond"):
                    noise_pred = transformer(
                        hidden_states=latent_input, timestep=timestep / 1000,
                        encoder_hidden_states=prompt_embeds,
                        encoder_hidden_states_mask=prompt_mask,
                        img_shapes=img_shapes, img_mask=image_mask,
                        kv_cache=cond_cache, kv_cache_mode=kv_mode, return_dict=False)[0]
                noise_pred = noise_pred[:, -latents.size(1):]
                if do_cfg:
                    with torch.no_grad(), transformer.cache_context("uncond"):
                        neg_noise_pred = transformer(
                            hidden_states=latent_input, timestep=timestep / 1000,
                            encoder_hidden_states=neg_embeds,
                            encoder_hidden_states_mask=neg_mask,
                            img_shapes=img_shapes, img_mask=neg_image_mask,
                            kv_cache=neg_cache, kv_cache_mode=kv_mode, return_dict=False)[0]
                    neg_noise_pred = neg_noise_pred[:, -latents.size(1):]
                    noise_pred = neg_noise_pred + request.cfg * (noise_pred - neg_noise_pred)
                latents = pipe.scheduler.step(
                    noise_pred, timestep_value, latents, return_dict=False)[0]
                self._report_staged_qwen_step(
                    request, hooks, started, index + 1, total_steps, latents)
                progress_bar.update()
        return latents, cancelled

    def _decode_staged_qwen(self, pipe: Any, latents: Any,
                            width: int, height: int) -> Any:
        """把 Qwen packed latent 解包、反归一化并解码成 PIL。"""
        torch = self._torch
        with torch.no_grad():
            latents = pipe._unpack_latents(  # noqa: SLF001
                latents, height, width, pipe.vae_scale_factor)
            latents = latents.to(pipe.vae.dtype)
            mean = torch.tensor(pipe.vae.config.latents_mean).view(
                1, pipe.vae.config.z_dim, 1, 1, 1).to(latents.device, latents.dtype)
            std = torch.tensor(pipe.vae.config.latents_std).view(
                1, pipe.vae.config.z_dim, 1, 1, 1).to(latents.device, latents.dtype)
            latents = latents * std + mean
            image = pipe.vae.decode(latents, return_dict=False)[0][:, :, 0]
            return pipe.image_processor.postprocess(image, output_type="pil")[0]

    def _generate_staged_qwen_condition(self, request: GenerationRequest,
                                        hooks: GenerationHooks | None = None
                                        ) -> GenerationResult:
        """Qwen 2.1 staged 单图条件生成：文本/视觉编码 → 条件 VAE → 去噪 → 解码。"""
        pipe = self._pipe
        torch = self._torch
        if pipe is None or torch is None:
            raise EngineUnavailable("base not loaded")
        started = time.perf_counter()
        seed = request.seed if request.seed is not None and request.seed >= 0 else int.from_bytes(
            os.urandom(4), "big") & 0x7FFFFFFF
        generator = torch.Generator(
            device=self._device if self._device != "cpu" else "cpu").manual_seed(seed)
        input_image, vae_image, input_size = self._prepare_staged_condition(
            pipe, request.condition_image)
        do_cfg = request.cfg > 1 and bool(request.negative_prompt)
        encoder = None
        transformer = None
        try:
            encoder = self._load_staged_text_encoder()
            pipe.text_encoder = encoder
            with torch.no_grad():
                prompt_embeds, prompt_mask, image_mask = pipe.encode_prompt(
                    prompt=request.prompt, image=[input_image], device=self._device)
                neg_embeds = neg_mask = neg_image_mask = None
                if do_cfg:
                    neg_embeds, neg_mask, neg_image_mask = pipe.encode_prompt(
                        prompt=request.negative_prompt, image=[input_image],
                        device=self._device)
            encoder = None
            self._release_staged_component("text_encoder")

            transformer = self._load_staged_transformer()
            pipe.transformer = transformer
            with torch.no_grad():
                latents, condition_latents = pipe.prepare_latents(
                    [vae_image], 1, transformer.config.in_channels,
                    request.height, request.width, prompt_embeds.dtype,
                    self._device, generator, None)
            img_shapes = self._staged_condition_shapes(pipe, input_size, request)
            latents, cancelled = self._denoise_staged_qwen_condition(
                request, latents, condition_latents, prompt_embeds, prompt_mask,
                image_mask, neg_embeds, neg_mask, neg_image_mask, img_shapes,
                generator, hooks, started, do_cfg)
            self._release_staged_component("transformer")
            transformer = None
            if cancelled:
                return GenerationResult(
                    data=b"", width=request.width, height=request.height, seed=seed,
                    inference_ms=int((time.perf_counter() - started) * 1000),
                    tiled_vae=True)
            image = self._decode_staged_qwen(pipe, latents, request.width, request.height)
            buffer = BytesIO()
            image.save(buffer, format="PNG")
            return GenerationResult(
                data=buffer.getvalue(), width=image.width, height=image.height,
                seed=seed, inference_ms=int((time.perf_counter() - started) * 1000),
                tiled_vae=True)
        finally:
            if encoder is not None:
                self._release_staged_component("text_encoder")
            if transformer is not None:
                self._release_staged_component("transformer")

    def _generate_staged_qwen(self, request: GenerationRequest,
                             hooks: GenerationHooks | None = None) -> GenerationResult:
        """编码 → 去噪 → 解码，阶段之间释放大组件。"""
        if request.condition_image is not None:
            return self._generate_staged_qwen_condition(request, hooks)
        pipe = self._pipe
        torch = self._torch
        if pipe is None or torch is None:
            raise EngineUnavailable("base not loaded")
        started = time.perf_counter()
        seed = request.seed if request.seed is not None and request.seed >= 0 else int.from_bytes(
            os.urandom(4), "big") & 0x7FFFFFFF
        generator = torch.Generator(
            device=self._device if self._device != "cpu" else "cpu").manual_seed(seed)
        total_steps = max(1, request.steps)
        snapshot_steps = set(hooks.snapshot_steps or ()) if hooks is not None else set()
        encoder = None
        transformer = None
        try:
            encoder = self._load_staged_text_encoder()
            pipe.text_encoder = encoder
            prompt_embeds, prompt_mask, _ = pipe.encode_prompt(
                prompt=request.prompt, device=self._device)
            do_cfg = request.cfg > 1 and bool(request.negative_prompt)
            neg_embeds = neg_mask = None
            if do_cfg:
                neg_embeds, neg_mask, _ = pipe.encode_prompt(
                    prompt=request.negative_prompt, device=self._device)
            encoder = None
            self._release_staged_component("text_encoder")

            transformer = self._load_staged_transformer()
            pipe.transformer = transformer
            latents: Any = None

            def step_callback(_pipe: Any, index: int, _timestep: Any,
                              callback_kwargs: dict[str, Any]) -> dict[str, Any]:
                step = index + 1
                elapsed_ms = int((time.perf_counter() - started) * 1000)
                if hooks is not None and hooks.cancel_check is not None and hooks.cancel_check():
                    _pipe._interrupt = True
                    return callback_kwargs
                if hooks is not None and hooks.on_step is not None:
                    hooks.on_step(step, total_steps, elapsed_ms)
                if (hooks is not None and hooks.on_snapshot is not None
                        and step in snapshot_steps and "latents" in callback_kwargs):
                    try:
                        png = self._decode_snapshot(
                            callback_kwargs["latents"], request.width, request.height)
                        hooks.on_snapshot(step, total_steps, png,
                                          request.width, request.height)
                    except Exception:  # noqa: BLE001 - 快照失败不影响主生成
                        logger.warning("[IMAGEGEN ENGINE] staged snapshot failed step=%s",
                                       step, exc_info=True)
                return callback_kwargs

            output = pipe(
                prompt_embeds=prompt_embeds, prompt_embeds_mask=prompt_mask,
                negative_prompt_embeds=neg_embeds,
                negative_prompt_embeds_mask=neg_mask,
                height=request.height, width=request.width,
                num_inference_steps=request.steps, true_cfg_scale=request.cfg,
                generator=generator, output_type="latent", return_dict=False,
                callback_on_step_end=step_callback,
                callback_on_step_end_tensor_inputs=["latents"])
            latents = output[0]
            self._release_staged_component("transformer")
            transformer = None
            if hooks is not None and hooks.cancel_check is not None and hooks.cancel_check():
                return GenerationResult(
                    data=b"", width=request.width, height=request.height,
                    seed=seed, inference_ms=int((time.perf_counter() - started) * 1000),
                    tiled_vae=True)

            with torch.no_grad():
                latents = pipe._unpack_latents(  # noqa: SLF001
                    latents, request.height, request.width, pipe.vae_scale_factor)
                latents = latents.to(pipe.vae.dtype)
                mean = torch.tensor(pipe.vae.config.latents_mean).view(
                    1, pipe.vae.config.z_dim, 1, 1, 1).to(latents.device, latents.dtype)
                std = torch.tensor(pipe.vae.config.latents_std).view(
                    1, pipe.vae.config.z_dim, 1, 1, 1).to(latents.device, latents.dtype)
                latents = latents * std + mean
                image = pipe.vae.decode(latents, return_dict=False)[0][:, :, 0]
                image = pipe.image_processor.postprocess(image, output_type="pil")[0]
            buffer = BytesIO()
            image.save(buffer, format="PNG")
            return GenerationResult(
                data=buffer.getvalue(), width=image.width, height=image.height,
                seed=seed, inference_ms=int((time.perf_counter() - started) * 1000),
                tiled_vae=True)
        finally:
            if encoder is not None:
                self._release_staged_component("text_encoder")
            if transformer is not None:
                self._release_staged_component("transformer")

    def _resolve_dtype(self, torch: Any) -> Any:
        value = (self._dtype_pref or "auto").strip().lower()
        if value == "float32":
            return torch.float32
        if value == "bfloat16":
            return torch.bfloat16
        if value == "float16":
            return torch.float16
        return torch.float16 if self._device != "cpu" else torch.float32

    def _set_scheduler(self, name: str) -> None:
        if self._pipe is None:
            return
        from diffusers import (  # noqa: PLC0415
            DDIMScheduler,
            DPMSolverMultistepScheduler,
            EulerAncestralDiscreteScheduler,
            EulerDiscreteScheduler,
        )
        mapping = {
            "euler": EulerDiscreteScheduler,
            "euler-a": EulerAncestralDiscreteScheduler,
            "dpmpp-2m-karras": DPMSolverMultistepScheduler,
            "ddim": DDIMScheduler,
        }
        cls = mapping.get((name or "euler").strip().lower(), EulerDiscreteScheduler)
        self._pipe.scheduler = cls.from_config(self._pipe.scheduler.config)

    @staticmethod
    def _is_oom(ex: BaseException) -> bool:
        name = type(ex).__name__.lower()
        return "outofmemory" in name or "out of memory" in str(ex).lower()


def single_safetensors(path: str | Path) -> Path | None:
    """单文件 SDXL：直接文件，或缓存目录中记录的入口权重。"""
    target = Path(path)
    if target.is_file() and target.suffix == ".safetensors":
        return target
    if not target.is_dir():
        return None
    marker = target / ".entry"
    if marker.is_file():
        candidate = target / marker.read_text(encoding="utf-8").strip()
        if candidate.is_file() and candidate.suffix == ".safetensors":
            return candidate
    if (target / "model_index.json").exists():
        return None
    files = sorted(target.glob("*.safetensors"))
    return files[0] if len(files) == 1 else None


def pipeline_class(path: str | Path) -> str | None:
    """读取 diffusers model_index 的 pipeline 类名。"""
    target = Path(path)
    if not target.is_dir():
        return None
    try:
        data = json.loads((target / "model_index.json").read_text(encoding="utf-8"))
        return str(data.get("_class_name") or "") or None
    except (OSError, ValueError):
        return None


def component_variant(path: str | Path) -> str | None:
    """完整 diffusers 目录优先使用 fp16 组件（若存在）。"""
    root = Path(path)
    if not root.is_dir():
        return None
    if any((component / "model.fp16.safetensors").exists()
           for component in (root / "unet", root / "text_encoder",
                             root / "text_encoder_2", root / "vae")):
        return "fp16"
    return None


def create_engine(settings: Any) -> ImageEngine:
    """按配置构造引擎；auto 在缺依赖时回退 dry-run 并告警。"""
    backend = str(settings.imagegen_backend).strip().lower()
    if backend == "dry-run":
        return DryRunEngine()
    if backend == "auto":
        try:
            import diffusers  # noqa: F401,PLC0415
        except Exception:  # noqa: BLE001
            logger.warning("[IMAGEGEN ENGINE] diffusers unavailable; fallback dry-run")
            return DryRunEngine()
    return DiffusersEngine(settings.imagegen_device, settings.imagegen_dtype,
                           settings.imagegen_local_files_only,
                           settings.imagegen_staged_qwen,
                           settings.imagegen_staged_z_image,
                           settings.imagegen_qwen_cpu_offload,
                           settings.imagegen_condition_area)


def engine_capabilities(settings: Any, engine: ImageEngine,
                        loaded_base_digest: str | None = None,
                        loaded_model_id: str | None = None,
                        loaded_vram_mb: int | None = None,
                        peak_vram_mb: int | None = None,
                        loaded_at: str | None = None,
                        last_used_at: str | None = None,
                        idle_ttl_seconds: int | None = None) -> ImageGenCapabilities:
    """构造 NODE_REGISTER 能力对象（含当前驻留状态）。"""
    return ImageGenCapabilities(
        modelFamily=getattr(engine, "model_family", "sdxl"),
        loadedBaseDigest=loaded_base_digest,
        maxResolution=settings.imagegen_max_resolution,
        lora=True,
        controlnet=False,
        watermark=settings.imagegen_watermark,
        nsfw=bool(settings.imagegen_nsfw and settings.imagegen_nsfw_model_uri),
        schedulers=list(engine.schedulers),
        imageConditioning=bool(getattr(engine, "supports_condition", False)),
        maxConditionImages=1 if getattr(engine, "supports_condition", False) else 0,
        conditionRoles=(["subject"] if getattr(engine, "supports_condition", False) else []),
        loadedModelId=loaded_model_id,
        loadedVramMb=loaded_vram_mb,
        peakVramMb=peak_vram_mb,
        loadedAt=loaded_at,
        lastUsedAt=last_used_at,
        idleTtlSeconds=idle_ttl_seconds,
    )


def _release_host_memory(torch_module: Any) -> None:
    """卸载后归还 host allocator 缓存；page cache 由内核按压力回收。"""
    if torch_module is not None:
        try:
            host_empty = getattr(torch_module._C, "_host_emptyCache", None)
            if host_empty is not None:
                host_empty()
        except Exception:  # noqa: BLE001 - 不同 torch 版本兼容
            pass
    gc.collect()
    try:
        import ctypes  # noqa: PLC0415

        ctypes.CDLL("libc.so.6").malloc_trim(0)
    except Exception:  # noqa: BLE001 - 非 glibc 环境忽略
        pass
