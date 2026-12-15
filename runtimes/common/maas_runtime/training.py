# AI-MaaS - AI Model as a Service Platform
# Copyright (c) 2026 清如许 <solomonxu@163.com>
# SPDX-License-Identifier: Apache-2.0

"""训练参数模型：backend/precision + LoRA 超参（从 trainSpec 解析）。"""

from __future__ import annotations

from dataclasses import dataclass, field
from typing import Any, Mapping

from maas_runtime.device import DEVICE_CPU, DEVICE_DRY_RUN, normalize_backend, resolve_device

DEFAULT_TARGET_MODULES: tuple[str, ...] = ("q_proj", "v_proj")
VALID_PRECISIONS: tuple[str, ...] = ("bf16", "fp16", "fp32", "fp8", "int8", "int4")


def _pick(params: Mapping[str, Any], *keys: str, default: Any = None) -> Any:
    """按优先级取第一个存在的键（兼容 camelCase 与 snake_case）。"""
    for key in keys:
        if key in params and params[key] is not None:
            return params[key]
    return default


@dataclass(frozen=True)
class LoRAConfig:
    """LoRA 超参。"""

    r: int = 8
    alpha: int = 16
    dropout: float = 0.05
    target_modules: tuple[str, ...] = DEFAULT_TARGET_MODULES


@dataclass(frozen=True)
class TrainConfig:
    """训练配置（含解析后的设备与精度）。"""

    backend: str = "dry-run"
    device: str = DEVICE_DRY_RUN
    precision: str = "fp32"
    lora: LoRAConfig = field(default_factory=LoRAConfig)
    lr: float = 2e-4
    epochs: int = 3
    max_seq_len: int = 2048
    per_device_batch_size: int = 1
    grad_accum_steps: int = 4
    #: 图像训练分辨率（扩散/多模态）；0 表示由策略取默认值
    image_size: int = 0

    @property
    def mode(self) -> str:
        """运行模式：dry-run / cpu / rocm-gpu / cuda-gpu。"""
        from maas_runtime.device import resolve_mode

        return resolve_mode(self.device)

    @classmethod
    def from_spec(cls, spec: Mapping[str, Any]) -> "TrainConfig":
        """从 trainSpec（dict）解析配置；缺省向后兼容为 dry-run。"""
        backend = normalize_backend(spec.get("backend"))
        device = resolve_device(backend)
        hyper = _pick(spec, "hyperparams", default={}) or {}
        if not isinstance(hyper, Mapping):
            hyper = {}

        precision = _pick(spec, "precision", default=_pick(hyper, "precision"))
        if precision not in VALID_PRECISIONS:
            # ROCm/GPU 默认 bf16（fp16 在 ROCm 上易 NaN），CPU/dry-run 默认 fp32
            precision = "fp32" if device in (DEVICE_CPU, DEVICE_DRY_RUN) else "bf16"

        targets = _pick(hyper, "targetModules", "target_modules")
        if isinstance(targets, str):
            targets = tuple(t.strip() for t in targets.split(",") if t.strip())

        lora = LoRAConfig(
            r=int(_pick(hyper, "loraR", "lora_r", default=8)),
            alpha=int(_pick(hyper, "loraAlpha", "lora_alpha", default=16)),
            dropout=float(_pick(hyper, "loraDropout", "lora_dropout", default=0.05)),
            target_modules=tuple(targets) if targets else DEFAULT_TARGET_MODULES,
        )

        return cls(
            backend=backend,
            device=device,
            precision=str(precision),
            lora=lora,
            lr=float(_pick(hyper, "lr", "learningRate", "learning_rate", default=2e-4)),
            epochs=int(_pick(hyper, "epochs", default=3)),
            max_seq_len=int(_pick(hyper, "maxSeqLen", "max_seq_len", default=2048)),
            per_device_batch_size=int(
                _pick(hyper, "perDeviceBatchSize", "per_device_batch_size", default=1)
            ),
            grad_accum_steps=int(
                _pick(hyper, "gradAccumSteps", "grad_accum_steps", default=4)
            ),
            image_size=int(_pick(hyper, "imageSize", "image_size", "resolution", default=0) or 0),
        )
