# AI-MaaS - AI Model as a Service Platform
# Copyright (c) 2026 清如许 <solomonxu@163.com>
# SPDX-License-Identifier: Apache-2.0

"""推理后端抽象与统一结果类型。"""

from __future__ import annotations

from dataclasses import dataclass, field
from typing import Any, Protocol


@dataclass
class GenerationResult:
    """一次生成的统一结果。"""

    text: str
    prompt_tokens: int = 0
    completion_tokens: int = 0
    finish_reason: str = "stop"
    extra: dict[str, Any] = field(default_factory=dict)


@dataclass
class StreamChunk:
    """流式生成的单个增量。"""

    text: str
    finished: bool = False
    finish_reason: str | None = None
    prompt_tokens: int = 0
    completion_tokens: int = 0


@dataclass
class LoadRequest:
    """加载请求（本地路径 + 参数）。"""

    base_local: str
    lora_local: str | None = None
    lora_name: str | None = None
    precision: str | None = None
    device: str = "cpu"
    max_loras: int = 1
    max_lora_rank: int = 16
    gpu_memory_util: float | None = None
    max_model_len: int | None = None


class InferenceBackend(Protocol):
    """推理后端契约：vLLM / transformers+PEFT / dry-run。"""

    name: str

    def load(self, request: LoadRequest) -> None:
        """加载基模与可选 LoRA。"""

    def generate(self, messages: list[dict[str, str]], *, model: str | None,
                 max_tokens: int, temperature: float = 0.7) -> GenerationResult:
        """按 OpenAI messages 生成。"""

    def unload(self) -> None:
        """释放模型。"""

    def loaded_adapters(self) -> list[dict[str, Any]]:
        """已加载 LoRA 列表。"""

    def health(self) -> dict[str, Any]:
        """健康信息（backend/device/loaded）。"""


class BackendUnavailable(RuntimeError):
    """后端依赖缺失（如未安装 vllm/transformers）。"""
