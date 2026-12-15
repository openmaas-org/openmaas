# AI-MaaS - AI Model as a Service Platform
# Copyright (c) 2026 清如许 <solomonxu@163.com>
# SPDX-License-Identifier: Apache-2.0

"""transformers + PEFT 后端：CPU / 小模型 / LoRA 调试。

依赖（可选，惰性导入）：torch / transformers / peft。
"""

from __future__ import annotations

import logging
from typing import Any

from inference_worker.backends.base import (
    BackendUnavailable,
    GenerationResult,
    InferenceBackend,
    LoadRequest,
)

logger = logging.getLogger(__name__)


class TransformersBackend(InferenceBackend):
    """transformers + PEFT 推理后端。"""

    name = "transformers"

    def __init__(self) -> None:
        self._model: Any = None
        self._tokenizer: Any = None
        self._request: LoadRequest | None = None
        self._device = "cpu"
        self._adapted = False

    def load(self, request: LoadRequest) -> None:
        try:
            import torch  # noqa: PLC0415
            from transformers import AutoModelForCausalLM, AutoTokenizer  # noqa: PLC0415
        except Exception as ex:  # noqa: BLE001
            raise BackendUnavailable("transformers/torch not installed") from ex

        self._device = _torch_device(torch, request.device)
        dtype = _torch_dtype(torch, request.precision, self._device)
        logger.info("[BACKEND transformers] load base=%s device=%s dtype=%s",
                    request.base_local, self._device, dtype)
        self._tokenizer = AutoTokenizer.from_pretrained(request.base_local,
                                                        trust_remote_code=True)
        self._model = AutoModelForCausalLM.from_pretrained(
            request.base_local, torch_dtype=dtype, trust_remote_code=True)
        if request.lora_local:
            try:
                from peft import PeftModel  # noqa: PLC0415
            except Exception as ex:  # noqa: BLE001
                raise BackendUnavailable("peft not installed") from ex
            logger.info("[BACKEND transformers] attach LoRA=%s", request.lora_local)
            self._model = PeftModel.from_pretrained(self._model, request.lora_local)
            self._adapted = True
        self._model.to(self._device)
        self._model.eval()
        self._request = request

    def generate(self, messages: list[dict[str, str]], *, model: str | None,
                 max_tokens: int, temperature: float = 0.7) -> GenerationResult:
        import torch  # noqa: PLC0415

        prompt = self._render(messages)
        inputs = self._tokenizer(prompt, return_tensors="pt").to(self._device)
        with torch.no_grad():
            output = self._model.generate(
                **inputs, max_new_tokens=max_tokens, do_sample=temperature > 0,
                temperature=max(temperature, 0.01), pad_token_id=self._tokenizer.eos_token_id)
        generated = output[0][inputs["input_ids"].shape[-1]:]
        text = self._tokenizer.decode(generated, skip_special_tokens=True).strip()
        return GenerationResult(
            text=text, prompt_tokens=int(inputs["input_ids"].shape[-1]),
            completion_tokens=int(generated.shape[-1]), finish_reason="stop",
            extra={"device": self._device, "adapted": self._adapted})

    def unload(self) -> None:
        self._model = None
        self._tokenizer = None
        self._request = None
        self._adapted = False

    def loaded_adapters(self) -> list[dict[str, Any]]:
        if self._request and self._request.lora_local:
            return [{"name": self._request.lora_name, "path": self._request.lora_local}]
        return []

    def health(self) -> dict[str, Any]:
        return {"backend": self.name, "device": self._device,
                "loaded": self._model is not None, "adapted": self._adapted}

    def _render(self, messages: list[dict[str, str]]) -> str:
        """优先用 chat template；不可用时退化为纯文本拼接。"""
        template = getattr(self._tokenizer, "apply_chat_template", None)
        if template is not None:
            try:
                return template(messages, tokenize=False, add_generation_prompt=True)
            except Exception:  # noqa: BLE001 - 无模板时退化
                logger.warning("[BACKEND transformers] chat template 不可用，退化为纯文本")
        return "\n".join(f"{m.get('role', 'user')}: {m.get('content', '')}"
                         for m in messages) + "\nassistant:"


def _torch_device(torch: Any, device: str) -> str:
    if device.startswith("cuda") and not bool(getattr(torch.cuda, "is_available",
                                                     lambda: False)()):
        logger.warning("[BACKEND transformers] device=%s 不可用，回退 cpu", device)
        return "cpu"
    return device


def _torch_dtype(torch: Any, precision: str | None, device: str) -> Any:
    if device == "cpu" or not precision or precision == "fp32":
        return torch.float32
    if precision == "fp16":
        return torch.float16
    return torch.bfloat16
