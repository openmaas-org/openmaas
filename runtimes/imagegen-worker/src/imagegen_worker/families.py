# AI-MaaS - AI Model as a Service Platform
# Copyright (c) 2026 清如许 <solomonxu@163.com>
# SPDX-License-Identifier: Apache-2.0

"""ImageGen 模型家族适配层。

每个家族只负责“如何加载/如何生成”的差异；DiffusersEngine 负责设备、生命周期、
共享缓存和 worker 协议。新增模型时优先新增 Adapter，而不是继续扩展 if/else。
"""

from __future__ import annotations

from dataclasses import dataclass
from typing import Any


@dataclass(frozen=True)
class FamilySpec:
    """模型家族元数据。"""

    key: str
    label: str
    staged_supported: bool = False


QWEN_IMAGE = FamilySpec("qwen-image", "Qwen-Image", staged_supported=True)
Z_IMAGE = FamilySpec("z-image", "Z-Image", staged_supported=False)
SDXL = FamilySpec("sdxl", "SDXL", staged_supported=False)
GENERIC = FamilySpec("generic", "Generic Diffusers", staged_supported=False)


def detect_family(path: Any) -> FamilySpec:
    """从 diffusers model_index._class_name 识别家族；未知时回退 generic。"""
    from imagegen_worker.engine import pipeline_class  # noqa: PLC0415

    name = (pipeline_class(path) or "").lower()
    if "qwenimage" in name or "qwen-image" in name:
        return QWEN_IMAGE
    if "zimage" in name or "z-image" in name:
        return Z_IMAGE
    if "stablediffusion" in name or "sdxl" in name:
        return SDXL
    return GENERIC


class FamilyAdapter:
    """家族适配器基类；默认复用通用 diffusers 生成路径。"""

    spec = GENERIC

    def __init__(self, engine: Any) -> None:
        self.engine = engine

    def load(self, base_path: Any) -> None:
        raise NotImplementedError

    def generate(self, request: Any, hooks: Any = None) -> Any:
        return self.engine._generate_standard(request, hooks)


class SdxlAdapter(FamilyAdapter):
    """Stable Diffusion XL。"""

    spec = SDXL

    def load(self, base_path: Any) -> None:
        self.engine._load_sdxl(base_path)


class QwenImageAdapter(FamilyAdapter):
    """Qwen-Image（含 staged PoC）。"""

    spec = QWEN_IMAGE

    def load(self, base_path: Any) -> None:
        self.engine._load_qwen(base_path)


class ZImageAdapter(FamilyAdapter):
    """Z-Image 系列；支持 staged 或通用 diffusers 加载。"""

    spec = Z_IMAGE

    def load(self, base_path: Any) -> None:
        self.engine._load_z_image(base_path)

    def generate(self, request: Any, hooks: Any = None) -> Any:
        if self.engine._staged_z_image:
            return self.engine._generate_staged_z(request, hooks)
        return self.engine._generate_standard(request, hooks)


class GenericAdapter(FamilyAdapter):
    """未知 diffusers pipeline 的保守回退。"""

    spec = GENERIC

    def load(self, base_path: Any) -> None:
        self.engine._family = "generic"
        self.engine._load_generic_diffusers(base_path)


_ADAPTERS = {
    QWEN_IMAGE.key: QwenImageAdapter,
    Z_IMAGE.key: ZImageAdapter,
    SDXL.key: SdxlAdapter,
    GENERIC.key: GenericAdapter,
}


def adapter_for(engine: Any, path: Any) -> FamilyAdapter:
    """创建模型家族适配器。"""
    return _ADAPTERS[detect_family(path).key](engine)
