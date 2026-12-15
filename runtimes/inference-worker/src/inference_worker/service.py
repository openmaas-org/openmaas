# AI-MaaS - AI Model as a Service Platform
# Copyright (c) 2026 清如许 <solomonxu@163.com>
# SPDX-License-Identifier: Apache-2.0

"""推理服务门面：封装后端 + 基模/LoRA 元信息，供 HTTP 层调用。"""

from __future__ import annotations

import logging
from collections.abc import Iterator
from dataclasses import replace
from typing import Any

from inference_worker.backends.base import GenerationResult, InferenceBackend, LoadRequest, StreamChunk

logger = logging.getLogger(__name__)


class InferenceService:
    """单个端点的推理服务（一个基模 + 0/1 个 LoRA）。"""

    def __init__(self, backend: InferenceBackend, request: LoadRequest,
                 backend_name: str, device: str, model_id: str) -> None:
        self._backend = backend
        self._request = request
        self._backend_name = backend_name
        self._device = device
        self._model_id = model_id

    @property
    def backend_name(self) -> str:
        return self._backend_name

    @property
    def model_id(self) -> str:
        return self._model_id

    @property
    def device(self) -> str:
        """推理设备（cpu/cuda:0/rocm）。"""
        return self._device

    @property
    def base_local(self) -> str:
        """当前加载的基模本地路径（缓存 GC 保护）。"""
        return self._request.base_local

    @property
    def lora_local(self) -> str | None:
        """当前加载的 LoRA 本地路径（缓存 GC 保护）。"""
        return self._request.lora_local

    @property
    def lora_name(self) -> str | None:
        return self._request.lora_name

    def chat(self, messages: list[dict[str, str]], *, model: str | None,
             max_tokens: int, temperature: float = 0.7) -> GenerationResult:
        return self._backend.generate(messages, model=model, max_tokens=max_tokens,
                                      temperature=temperature)

    def stream_chat(self, messages: list[dict[str, str]], *, model: str | None,
                    max_tokens: int, temperature: float = 0.7) -> Iterator[StreamChunk]:
        """流式生成；后端不支持时退化为分段返回。"""
        stream = getattr(self._backend, "stream", None)
        if callable(stream):
            yield from stream(messages, model=model, max_tokens=max_tokens,
                              temperature=temperature)
            return
        result = self.chat(messages, model=model, max_tokens=max_tokens,
                           temperature=temperature)
        for start in range(0, len(result.text), 24):
            yield StreamChunk(text=result.text[start:start + 24])
        yield StreamChunk(text="", finished=True, finish_reason=result.finish_reason,
                          prompt_tokens=result.prompt_tokens,
                          completion_tokens=result.completion_tokens)

    def complete(self, prompt: str, *, model: str | None, max_tokens: int,
                 temperature: float = 0.7) -> GenerationResult:
        """原始 prompt 补全；后端不支持时退化为 chat。"""
        complete = getattr(self._backend, "complete", None)
        if callable(complete):
            return complete(prompt, model=model, max_tokens=max_tokens,
                            temperature=temperature)
        messages = [{"role": "user", "content": prompt}]
        return self.chat(messages, model=model, max_tokens=max_tokens,
                         temperature=temperature)

    def load_lora(self, lora_local: str, lora_name: str) -> None:
        """加载/切换 LoRA（重建后端请求）。"""
        logger.info("[SERVICE load-lora] name=%s path=%s", lora_name, lora_local)
        self._request = replace(self._request, lora_local=lora_local, lora_name=lora_name)
        self._backend.load(self._request)

    def unload_lora(self) -> None:
        """卸载 LoRA，回退到基模。"""
        logger.info("[SERVICE unload-lora] base=%s", self._request.base_local)
        self._request = replace(self._request, lora_local=None, lora_name=None)
        self._backend.load(self._request)

    def loaded_adapters(self) -> list[dict[str, Any]]:
        return self._backend.loaded_adapters()

    def health(self) -> dict[str, Any]:
        info = self._backend.health()
        info.update({"device": self._device, "loraName": self._request.lora_name,
                     "baseLocal": self._request.base_local})
        return info
