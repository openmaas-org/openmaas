# AI-MaaS - AI Model as a Service Platform
# Copyright (c) 2026 清如许 <solomonxu@163.com>
# SPDX-License-Identifier: Apache-2.0

"""dry-run 后端：不加载模型，返回可预测的 mock 输出与 spec 回显。"""

from __future__ import annotations

from typing import Any

from inference_worker.backends.base import (
    GenerationResult,
    InferenceBackend,
    LoadRequest,
)

_DEFAULT_ECHO = "（dry-run）未加载真实模型，这是模拟回答。"


class DryRunBackend(InferenceBackend):
    """dry-run 后端：不占显存/内存，供 E2E 与无依赖环境使用。"""

    name = "dry-run"

    def __init__(self) -> None:
        self._loaded = False
        self._request: LoadRequest | None = None

    def load(self, request: LoadRequest) -> None:
        self._loaded = True
        self._request = request

    def generate(self, messages: list[dict[str, str]], *, model: str | None,
                 max_tokens: int, temperature: float = 0.7) -> GenerationResult:
        last_user = next((m.get("content", "") for m in reversed(messages)
                          if m.get("role") == "user"), "")
        prompt = last_user.strip() or "(empty)"
        adapted = "LoRA" if self._request and self._request.lora_local else "base"
        text = f"[{adapted}:{model or 'base'}] {_DEFAULT_ECHO} 你说了：{prompt[:128]}"
        prompt_tokens = _rough_tokens("".join(m.get("content", "") for m in messages))
        return GenerationResult(
            text=text, prompt_tokens=prompt_tokens,
            completion_tokens=_rough_tokens(text), finish_reason="stop",
            extra={"dryRun": True, "adapted": adapted})

    def unload(self) -> None:
        self._loaded = False
        self._request = None

    def loaded_adapters(self) -> list[dict[str, Any]]:
        if self._request and self._request.lora_local:
            return [{"name": self._request.lora_name, "path": self._request.lora_local,
                     "loadedAt": None}]
        return []

    def health(self) -> dict[str, Any]:
        return {"backend": self.name, "loaded": self._loaded, "dryRun": True}


def _rough_tokens(text: str) -> int:
    """粗略 token 估算（按字符数 / 4，仅用于 dry-run 展示）。"""
    return max(1, len(text) // 4)
