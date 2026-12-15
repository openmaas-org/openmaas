# AI-MaaS - AI Model as a Service Platform
# Copyright (c) 2026 清如许 <solomonxu@163.com>
# SPDX-License-Identifier: Apache-2.0

"""静态注册表（SPI 扩展点）。

- 通过 ``@register(kind, name)`` 装饰器注册实现；
- ``load_builtin()`` 用 ``importlib`` **显式**导入内置模块（不做目录扫描，避免不可控发现）；
- 新增方法/模型格式/数据来源 = 新增模块 + 注册一行（不改核心编排）。
"""

from __future__ import annotations

import importlib
from typing import Any, Callable, Dict, TypeVar

MODEL_LOADER = "model_loader"
DATASET_LOADER = "dataset_loader"
STRATEGY = "strategy"

_REGISTRIES: Dict[str, Dict[str, Any]] = {}

T = TypeVar("T")

# 内置模块（显式清单；新增实现须在此登记，受 check-trainer-plugins.sh 守护）
_BUILTIN_MODULES = (
    "model_trainer.training.loaders.model_hf",
    "model_trainer.training.loaders.model_whisper",
    "model_trainer.training.loaders.model_llava",
    "model_trainer.training.loaders.model_st",
    "model_trainer.training.loaders.model_diffusers",
    "model_trainer.training.loaders.model_tabular",
    "model_trainer.training.loaders.model_timeseries",
    "model_trainer.training.loaders.model_pointcloud_scratch",
    "model_trainer.training.loaders.model_robot_scratch",
    "model_trainer.training.loaders.dataset_text",
    "model_trainer.training.loaders.dataset_audio",
    "model_trainer.training.loaders.dataset_multimodal",
    "model_trainer.training.loaders.dataset_pair",
    "model_trainer.training.loaders.dataset_preference",
    "model_trainer.training.loaders.dataset_tabular",
    "model_trainer.training.loaders.dataset_timeseries",
    "model_trainer.training.loaders.dataset_image_class",
    "model_trainer.training.loaders.dataset_video_class",
    "model_trainer.training.loaders.dataset_multiview",
    "model_trainer.training.loaders.dataset_pointcloud",
    "model_trainer.training.loaders.dataset_video_vqa",
    "model_trainer.training.loaders.dataset_video_pair",
    "model_trainer.training.loaders.dataset_robot",
    "model_trainer.training.loaders.dataset_robot_eval",
    "model_trainer.training.strategies.hf_peft",
    "model_trainer.training.strategies.whisper_lora",
    "model_trainer.training.strategies.vlm_lora",
    "model_trainer.training.strategies.eval_task",
    "model_trainer.training.strategies.embedding_sft",
    "model_trainer.training.strategies.reranker_sft",
    "model_trainer.training.strategies.diffusers_lora",
    "model_trainer.training.strategies.grpo_rule",
    "model_trainer.training.strategies.dpo_hf",
    "model_trainer.training.strategies.tabular_train",
    "model_trainer.training.strategies.patchtst_train",
    "model_trainer.training.strategies.vit_lora",
    "model_trainer.training.strategies.tts_lora",
    "model_trainer.training.strategies.clip_contrastive",
    "model_trainer.training.strategies.colbert_late_interaction",
    "model_trainer.training.strategies.distill_logit",
    "model_trainer.training.strategies.qat_lora",
    "model_trainer.training.strategies.video_class",
    "model_trainer.training.strategies.multiview_diffusion_lora",
    "model_trainer.training.strategies.video_diffusion_lora",
    "model_trainer.training.strategies.pointnet2_class",
    "model_trainer.training.strategies.video_vlm_lora",
    "model_trainer.training.strategies.robot_bc",
    "model_trainer.training.strategies.robot_act",
    "model_trainer.training.strategies.robot_diffusion",
    "model_trainer.training.strategies.robot_act_official",
    "model_trainer.training.strategies.robot_rollout_eval",
)

_loaded = False


def register(kind: str, name: str) -> Callable[[T], T]:
    """注册装饰器：``@register(MODEL_LOADER, "hf")``。"""

    def deco(obj: T) -> T:
        _REGISTRIES.setdefault(kind, {})[name] = obj
        return obj

    return deco


def get(kind: str, name: str) -> Any:
    """按类型与名称取实现；不存在抛 KeyError。"""
    return _REGISTRIES.get(kind, {})[name]


def names(kind: str) -> list[str]:
    """返回某类型已注册名称（排序）。"""
    return sorted(_REGISTRIES.get(kind, {}).keys())


def has(kind: str, name: str) -> bool:
    """是否存在某实现。"""
    return name in _REGISTRIES.get(kind, {})


def load_builtin() -> None:
    """显式导入内置实现模块（幂等）。"""
    global _loaded
    if _loaded:
        return
    for module in _BUILTIN_MODULES:
        importlib.import_module(module)
    _loaded = True
