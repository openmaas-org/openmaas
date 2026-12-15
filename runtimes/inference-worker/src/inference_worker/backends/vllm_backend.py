# AI-MaaS - AI Model as a Service Platform
# Copyright (c) 2026 清如许 <solomonxu@163.com>
# SPDX-License-Identifier: Apache-2.0

"""vLLM 后端：GPU 推理，``--enable-lora`` 语义加载 LoRA。

依赖（可选，惰性导入）：vllm。
"""

from __future__ import annotations

import logging
import os
import signal
import threading
import time
import uuid
from collections.abc import Iterator
from typing import Any

from inference_worker.backends.base import (
    BackendUnavailable,
    GenerationResult,
    InferenceBackend,
    LoadRequest,
    StreamChunk,
)

logger = logging.getLogger(__name__)

#: vLLM 未显式配置 gpu_memory_utilization 时的默认比例（与 vLLM 0.20.x 对齐）。
_VLLM_DEFAULT_GPU_MEM_UTIL = 0.92


class GpuMemoryInsufficient(RuntimeError):
    """GPU 可用显存不足以满足本次加载预算。"""


def _preflight_gpu_memory(device: str, requested: float | None) -> None:
    """加载前检查同卡可用显存，避免 vLLM 启动后才暴露为晦涩错误。"""
    try:
        import torch  # noqa: PLC0415

        if not torch.cuda.is_available():
            return
        free_bytes, total_bytes = torch.cuda.mem_get_info(device)
    except Exception:  # noqa: BLE001 - 预检不可用时交由 vLLM 自身校验
        logger.debug("[BACKEND vllm] gpu memory preflight unavailable", exc_info=True)
        return
    util = _VLLM_DEFAULT_GPU_MEM_UTIL if requested is None else max(0.05, min(0.95, requested))
    # 与 vLLM 自身校验保持一致：free >= util * total，不额外加余量，
    # 否则少量驱动/上下文占用会造成“卸载后仍误报”的假阴性。
    required = int(total_bytes * util)
    if free_bytes >= required:
        return
    gib = 1024 ** 3
    raise GpuMemoryInsufficient(
        f"GPU 显存不足：本次加载按 gpu_memory_util={util:.2f} 需要约 "
        f"{required / gib:.1f} GiB，当前仅空闲 {free_bytes / gib:.1f} GiB"
        f"（总显存 {total_bytes / gib:.1f} GiB）。"
        "请先释放同卡上的图像生成/推理模型，或降低 gpu_memory_util 后重试。")


class VllmBackend(InferenceBackend):
    """vLLM 推理后端（OpenAI 兼容语义，含 LoRARequest）。"""

    name = "vllm"

    def __init__(self) -> None:
        self._llm: Any = None
        self._request: LoadRequest | None = None
        self._tokenizer: Any = None
        # LLMEngine 非线程安全；M0 单 worker 串行生成。
        self._generation_lock = threading.Lock()

    def load(self, request: LoadRequest) -> None:
        try:
            from vllm import LLM  # noqa: PLC0415
        except Exception as ex:  # noqa: BLE001
            raise BackendUnavailable("vllm not installed") from ex

        _preflight_gpu_memory(request.device, request.gpu_memory_util)
        enable_lora = bool(request.lora_local)
        logger.info("[BACKEND vllm] load base=%s enableLora=%s maxLoras=%s maxLoraRank=%s",
                    request.base_local, enable_lora, request.max_loras, request.max_lora_rank)
        kwargs: dict[str, Any] = {
            "model": request.base_local,
            "trust_remote_code": True,
            "enable_lora": enable_lora,
            "max_loras": request.max_loras,
            "max_lora_rank": request.max_lora_rank,
        }
        # vLLM dtype 取值：auto/half/float16/bfloat16/float/float32（非 bf16/fp16/fp32）
        dtype_map = {"bf16": "bfloat16", "fp16": "float16", "fp32": "float32"}
        if request.precision in dtype_map:
            kwargs["dtype"] = dtype_map[request.precision]
        # 显存占用：未显式配置时保持 vLLM 默认自动预算，避免小模型参数压垮大模型
        if request.gpu_memory_util is not None:
            kwargs["gpu_memory_utilization"] = request.gpu_memory_util
        # 最大上下文长度：优先 per-endpoint ServeSpec.maxModelLen，缺省用模型自带配置
        if request.max_model_len:
            kwargs["max_model_len"] = request.max_model_len
        try:
            self._llm = LLM(**kwargs)
        except Exception:
            _cleanup_orphan_engine()
            raise
        self._tokenizer = self._llm.get_tokenizer()
        self._request = request
        self._warmup()

    def _warmup(self) -> None:
        """加载后执行一次最小生成，触发 CUDA 图/内核预热并观测首 token 延迟。"""
        started = time.perf_counter()
        try:
            self.generate(
                [{"role": "user", "content": "ping"}],
                model=None, max_tokens=1, temperature=0.0)
            logger.info("[VLLM WARMUP] firstTokenMs=%.1f", (time.perf_counter() - started) * 1000)
        except Exception as exc:  # noqa: BLE001 - 预热失败不阻断加载
            logger.warning("[VLLM WARMUP] skipped after %.1fms: %s",
                           (time.perf_counter() - started) * 1000, exc)

    def generate(self, messages: list[dict[str, str]], *, model: str | None,
                 max_tokens: int, temperature: float = 0.7) -> GenerationResult:
        from vllm import SamplingParams  # noqa: PLC0415

        params = SamplingParams(max_tokens=max_tokens,
                                temperature=max(temperature, 0.0))
        lora_request = self._lora_request()
        with self._generation_lock:
            try:
                outputs = self._llm.chat(messages, params, lora_request=lora_request)
            except Exception as exc:  # noqa: BLE001 - 基座模型可能无 chat template
                if "chat template" not in str(exc).lower():
                    raise
                logger.warning("[BACKEND vllm] chat template unavailable, fallback to plain prompt")
                outputs = self._llm.generate([_plain_prompt(messages)], params,
                                             lora_request=lora_request)
        output = outputs[0]
        text = _normalize_text(output.outputs[0].text.strip())
        prompt_tokens = _token_count(output, "prompt_token_ids")
        completion_tokens = _token_count(output.outputs[0], "token_ids")
        return GenerationResult(
            text=text, prompt_tokens=prompt_tokens, completion_tokens=completion_tokens,
            finish_reason=getattr(output.outputs[0], "finish_reason", "stop") or "stop",
            extra={"adapted": lora_request is not None})

    def complete(self, prompt: str, *, model: str | None, max_tokens: int,
                 temperature: float = 0.7) -> GenerationResult:
        """原始 prompt 补全（基座模型无 chat template 时使用）。"""
        from vllm import SamplingParams  # noqa: PLC0415

        params = SamplingParams(max_tokens=max_tokens,
                                temperature=max(temperature, 0.0))
        with self._generation_lock:
            outputs = self._llm.generate([prompt], params,
                                         lora_request=self._lora_request())
        output = outputs[0]
        text = _normalize_text(output.outputs[0].text.strip())
        return GenerationResult(
            text=text,
            prompt_tokens=_token_count(output, "prompt_token_ids"),
            completion_tokens=_token_count(output.outputs[0], "token_ids"),
            finish_reason=getattr(output.outputs[0], "finish_reason", "stop") or "stop",
            extra={"adapted": self._request is not None and self._request.lora_local is not None})

    def stream(self, messages: list[dict[str, str]], *, model: str | None,
               max_tokens: int, temperature: float = 0.7) -> Iterator[StreamChunk]:
        """逐 token 流式生成（vLLM LLMEngine step）。"""
        if self._llm is None or self._tokenizer is None:
            raise BackendUnavailable("vllm model not loaded")
        from vllm import SamplingParams  # noqa: PLC0415

        try:
            prompt = self._tokenizer.apply_chat_template(
                messages, tokenize=False, add_generation_prompt=True)
        except Exception:  # noqa: BLE001 - 基座模型无 chat template
            logger.warning("[BACKEND vllm] chat template unavailable, fallback to plain prompt")
            prompt = _plain_prompt(messages)
        params = SamplingParams(max_tokens=max_tokens,
                                temperature=max(temperature, 0.0))
        request_id = uuid.uuid4().hex
        engine = self._llm.llm_engine
        previous = ""
        finished = False
        with self._generation_lock:
            engine.add_request(request_id, prompt, params,
                               lora_request=self._lora_request())
            try:
                while engine.has_unfinished_requests():
                    outputs = engine.step()
                    for output in outputs:
                        if output.request_id != request_id:
                            continue
                        text = _normalize_text(output.outputs[0].text)
                        delta = text[len(previous):]
                        previous = text
                        prompt_tokens = len(getattr(output, "prompt_token_ids", None) or [])
                        completion_tokens = len(output.outputs[0].token_ids)
                        if output.finished:
                            finished = True
                            yield StreamChunk(
                                text=delta, finished=True,
                                finish_reason=getattr(output.outputs[0], "finish_reason", None) or "stop",
                                prompt_tokens=prompt_tokens,
                                completion_tokens=completion_tokens)
                            return
                        if delta:
                            yield StreamChunk(text=delta, prompt_tokens=prompt_tokens,
                                              completion_tokens=completion_tokens)
            finally:
                if not finished:
                    engine.abort_request(request_id)

    def unload(self) -> None:
        self._llm = None
        self._tokenizer = None
        self._request = None
        _cleanup_orphan_engine()
        try:
            import torch  # noqa: PLC0415

            if torch.cuda.is_available():
                torch.cuda.empty_cache()
        except Exception:  # noqa: BLE001 - 释放失败可忽略
            pass

    def loaded_adapters(self) -> list[dict[str, Any]]:
        if self._request and self._request.lora_local:
            return [{"name": self._request.lora_name, "path": self._request.lora_local}]
        return []

    def health(self) -> dict[str, Any]:
        return {"backend": self.name, "loaded": self._llm is not None,
                "adapted": bool(self._request and self._request.lora_local)}

    def _lora_request(self) -> Any:
        if not (self._request and self._request.lora_local):
            return None
        from vllm.lora.request import LoRARequest  # noqa: PLC0415

        name = self._request.lora_name or "lora"
        return LoRARequest(name, 1, self._request.lora_local)


def _token_count(obj: Any, attr: str) -> int:
    values = getattr(obj, attr, None)
    return len(values) if values else 0


def _normalize_text(text: str) -> str:
    """兼容 byte-level tokenizer 的可见空格/换行标记（DeepSeek 等）。"""
    if "Ġ" not in text and "Ċ" not in text and "ĉ" not in text:
        return text
    return text.replace("Ġ", " ").replace("Ċ", "\n").replace("ĉ", "\t")


def _plain_prompt(messages: list[dict[str, str]]) -> str:
    """无 chat template 时的纯文本提示（基座模型兼容）。"""
    lines = [f"{m.get('role', 'user')}: {m.get('content', '')}" for m in messages]
    return "\n".join(lines) + "\nassistant:"


def _cleanup_orphan_engine() -> None:
    """清理 vLLM 失败/卸载后遗留的 EngineCore 子进程，避免显存泄漏。

    vLLM 进程可能已被 reparent 到 PID 1，multiprocessing.active_children() 不可见；
    单端点 worker 内按 cmdline 精确匹配清理。
    """
    current = os.getpid()
    for entry in os.listdir("/proc"):
        if not entry.isdigit():
            continue
        pid = int(entry)
        if pid == current:
            continue
        try:
            with open(f"/proc/{pid}/cmdline", "rb") as handle:
                cmdline = handle.read()
        except OSError:
            continue
        if b"VLLM::EngineCore" not in cmdline and b"multiprocessing.resource_tracker" not in cmdline:
            continue
        try:
            os.kill(pid, signal.SIGKILL)
            logger.warning("[BACKEND vllm] killed orphan pid=%s", pid)
        except OSError:
            pass
