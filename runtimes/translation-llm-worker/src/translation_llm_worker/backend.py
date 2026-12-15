"""翻译专用 vLLM 后端。

相比通用 inference-worker 的默认 vLLM 后端，这里强制按翻译端点优化：
- enforce_eager，避免首次请求触发长 torch.compile；
- 短上下文（默认 8192），降低编译和 KV cache 压力；
- 独立 worker 单模型，卸载时清理 EngineCore。
"""

from __future__ import annotations

import gc
import logging
from typing import Any

logger = logging.getLogger(__name__)


class TranslationLlmBackend:
    """单个翻译模型的 vLLM 生命周期。"""

    def __init__(self) -> None:
        self._llm: Any = None
        self._tokenizer: Any = None

    def load(self, model_path: str, *, gpu_memory_utilization: float = 0.25,
             max_model_len: int = 8192, enforce_eager: bool = True) -> None:
        """加载模型；显式启用 eager 以降低冷启动。"""
        from vllm import LLM  # noqa: PLC0415

        kwargs: dict[str, Any] = {
            "model": model_path,
            "trust_remote_code": True,
            "gpu_memory_utilization": gpu_memory_utilization,
            "max_model_len": max_model_len,
            "enforce_eager": enforce_eager,
            "disable_log_stats": True,
            "enable_lora": False,
        }
        logger.info("[TRANSLATION LLM] load path=%s maxLen=%s eager=%s util=%s",
                    model_path, max_model_len, enforce_eager, gpu_memory_utilization)
        self._llm = LLM(**kwargs)
        self._tokenizer = self._llm.get_tokenizer()

    def generate(self, messages: list[dict[str, Any]], *, max_tokens: int,
                 temperature: float = 0.2) -> str:
        """执行 chat completion；无 chat template 时回退纯文本。"""
        if self._llm is None:
            raise RuntimeError("translation llm not loaded")
        from vllm import SamplingParams  # noqa: PLC0415

        params = SamplingParams(max_tokens=max_tokens,
                                temperature=max(temperature, 0.0))
        try:
            outputs = self._llm.chat(messages, params)
        except Exception as exc:  # noqa: BLE001 - 基座模型可能无 chat template
            if "chat template" not in str(exc).lower():
                raise
            logger.warning("[TRANSLATION LLM] chat template unavailable, fallback plain")
            outputs = self._llm.generate([_plain_prompt(messages)], params)
        text = outputs[0].outputs[0].text.strip()
        return _normalize_text(text)

    def unload(self) -> None:
        """释放模型、EngineCore 与显存。"""
        self._llm = None
        self._tokenizer = None
        # 多模型 worker 不能按 cmdline 全局清理 EngineCore，否则会杀掉另一个
        # 正在加载/运行的翻译模型；依赖 vLLM 对象析构与进程组回收。
        gc.collect()
        try:
            import torch  # noqa: PLC0415

            if torch.cuda.is_available():
                torch.cuda.synchronize()
                torch.cuda.empty_cache()
                torch.cuda.ipc_collect()
        except Exception:  # noqa: BLE001 - 清理失败不影响进程
            pass


def _normalize_text(text: str) -> str:
    """兼容 byte-level tokenizer 的可见空格/换行标记。"""
    if "Ġ" not in text and "Ċ" not in text and "ĉ" not in text:
        return text
    return text.replace("Ġ", " ").replace("Ċ", "\n").replace("ĉ", "\t")


def _plain_prompt(messages: list[dict[str, Any]]) -> str:
    """无 chat template 时的纯文本提示。"""
    lines = [f"{item.get('role', 'user')}: {item.get('content', '')}"
             for item in messages]
    return "\n".join(lines) + "\nassistant:"
