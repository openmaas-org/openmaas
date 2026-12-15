"""翻译引擎适配层。"""

from __future__ import annotations

import logging
import os
import threading
import time
from pathlib import Path
from typing import Protocol

from translation_service.errors import TranslationError

logger = logging.getLogger(__name__)


class TranslationEngine(Protocol):
    """引擎最小契约。"""

    name: str

    def translate(self, text: str, source: str, target: str, model: str,
                  quality_profile: str | None = None, base_url: str | None = None,
                  glossary: dict[str, str] | None = None) -> str:
        """翻译单句；quality_profile 供高质量模式使用。"""


_ARGOS_CODES = {
    "zh-CN": "zh",
    "pt-BR": "pt",
}


class ArgosEngine:
    """Argos Translate 适配器。"""

    name = "argos"

    def __init__(self) -> None:
        _configure_sbd_fallback()
        self._cache: dict[tuple[str, str], object] = {}

    def translate(self, text: str, source: str, target: str, model: str,
                  quality_profile: str | None = None, base_url: str | None = None,
                  glossary: dict[str, str] | None = None) -> str:
        """调用 Argos；模型由 Argos 安装目录管理。"""
        from argostranslate.translate import get_translation_from_codes  # noqa: PLC0415

        argos_source = _ARGOS_CODES.get(source, source)
        argos_target = _ARGOS_CODES.get(target, target)
        key = (argos_source, argos_target)
        translation = self._cache.get(key)
        if translation is None:
            translation = get_translation_from_codes(argos_source, argos_target)
            if translation is None:
                raise RuntimeError(f"argos model missing: {source}->{target}")
            self._cache[key] = translation
        return translation.translate(text)


def _configure_sbd_fallback() -> None:
    """为暂无本地 MiniSBD 模型的 pilot 语言回退到英文 SBD。

    MiniSBD 模型默认从 GitHub 下载；离线/受限网络中首次使用某语言会长时间
    等待。句界仅影响切句，翻译服务本身已按句发送，缺失模型时回退 en 可避免
    首次请求超时。已存在语言仍使用自己的模型。
    """
    try:
        import minisbd.models as models  # noqa: PLC0415
        from argostranslate import settings  # noqa: PLC0415
        cache = Path(settings.data_dir) / "minisbd"
    except Exception:  # noqa: BLE001 - 非 Argos 环境忽略
        return
    for code in ("nl", "pl", "tr", "vi", "fa", "id", "ms", "cs", "sv", "da", "nb", "uk", "hi", "he", "th", "el", "bg"):
        if not (cache / f"{code}.onnx").exists():
            models.MODELS[code] = "en.onnx"


class LlmMtEngine:
    """平台 OpenAI 兼容 LLM-MT 适配器；用于 zh↔en 等高质量方向。"""

    name = "llm"

    def __init__(self) -> None:
        import httpx  # noqa: PLC0415

        base_url = os.environ.get("TRANSLATION_LLM_BASE_URL", "").rstrip("/")
        self._api_key = os.environ.get("TRANSLATION_LLM_API_KEY", "")
        if not base_url:
            raise RuntimeError("LLM-MT requires TRANSLATION_LLM_BASE_URL")
        self._default_base_url = base_url
        self._clients: dict[str, object] = {}
        self._state_lock = threading.Lock()
        self._failures = 0
        self._open_until = 0.0
        self._circuit_logged = False

    def translate(self, text: str, source: str, target: str, model: str,
                  quality_profile: str | None = None, base_url: str | None = None,
                  glossary: dict[str, str] | None = None) -> str:
        """调用 OpenAI-compatible chat completion。"""
        from translation_service.languages import language_name  # noqa: PLC0415

        endpoint = (base_url or self._default_base_url).rstrip("/")
        with self._state_lock:
            if time.monotonic() < self._open_until:
                logger.debug("event=translation.llm.circuit_open endpoint=%s", endpoint)
                raise TranslationError("LLM_CIRCUIT_OPEN", "LLM circuit open", 503)
        client = self._clients.get(endpoint)
        if client is None:
            if not self._api_key:
                raise RuntimeError("LLM-MT requires TRANSLATION_LLM_API_KEY")
            import httpx  # noqa: PLC0415
            client = httpx.Client(
                base_url=endpoint,
                headers={"Authorization": f"Bearer {self._api_key}"},
                timeout=float(os.environ.get("TRANSLATION_LLM_TIMEOUT_SECONDS", "30")),
            )
            self._clients[endpoint] = client

        prompt = (
            f"Translate from {language_name(source)} to {language_name(target)}. "
            "Preserve meaning, tone, names and idioms. Output only the translation.\n"
            f"{text}"
        )
        if glossary:
            terms = "; ".join(f"{source_text} => {target_text}"
                              for source_text, target_text in glossary.items())
            prompt = f"Required terminology: {terms}\n{prompt}"
        system = "You are a professional translator."
        temperature = 0.2
        if quality_profile == "high":
            system = ("You are a meticulous professional translator. Preserve terminology, "
                      "numbers, negation and formatting; prefer natural target-language style.")
            temperature = 0.1
        try:
            response = client.post("/chat/completions", json={
                "model": model,
                "messages": [
                    {"role": "system", "content": system},
                    {"role": "user", "content": prompt},
                ],
                "temperature": temperature,
                "max_tokens": 512,
            })
            response.raise_for_status()
            data = response.json()
            with self._state_lock:
                if self._circuit_logged:
                    logger.info("event=translation.llm.circuit_recovered endpoint=%s", endpoint)
                self._failures = 0
                self._open_until = 0.0
                self._circuit_logged = False
            return str(data["choices"][0]["message"]["content"]).strip()
        except TranslationError:
            raise
        except Exception as exc:
            self._record_failure(endpoint)
            if isinstance(exc, __import__("httpx").HTTPStatusError):
                code = f"LLM_UPSTREAM_{exc.response.status_code}"
                raise TranslationError(code, str(exc), 503) from exc
            if isinstance(exc, __import__("httpx").RequestError):
                raise TranslationError("LLM_UNAVAILABLE", str(exc), 503) from exc
            raise

    def _record_failure(self, endpoint: str) -> None:
        """记录 LLM 失败；连续 2 次失败后打开 30 秒熔断。"""
        with self._state_lock:
            self._failures += 1
            if self._failures >= 2 and not self._circuit_logged:
                self._open_until = time.monotonic() + 30.0
                self._circuit_logged = True
                logger.warning(
                    "event=translation.llm.circuit_open endpoint=%s failures=%s cooldownSeconds=30",
                    endpoint, self._failures)


class OpusMtEngine:
    """OPUS-MT / Marian 适配器；按方向懒加载。"""

    name = "opus"

    def __init__(self) -> None:
        self._models: dict[tuple[str, str], tuple[object, object]] = {}

    def translate(self, text: str, source: str, target: str, model: str,
                  quality_profile: str | None = None, base_url: str | None = None,
                  glossary: dict[str, str] | None = None) -> str:
        """调用 CTranslate2/Transformers OPUS 模型。"""
        import torch  # noqa: PLC0415
        from transformers import MarianMTModel, MarianTokenizer  # noqa: PLC0415

        torch.set_num_threads(max(1, int(os.environ.get("TRANSLATION_OPUS_THREADS", "4"))))
        key = (source, target)
        pair = self._models.get(key)
        if pair is None:
            tokenizer = MarianTokenizer.from_pretrained(model, local_files_only=True)
            translation_model = MarianMTModel.from_pretrained(
                model, local_files_only=True)
            translation_model.eval()
            # Marian 默认 generation_config.max_length=512；显式使用
            # max_new_tokens 时清掉 max_length，避免 transformers 反复告警。
            translation_model.generation_config.max_length = None
            pair = (tokenizer, translation_model)
            self._models[key] = pair
        tokenizer, translation_model = pair
        inputs = tokenizer([text], return_tensors="pt", padding=True)
        with torch.no_grad():
            generated = translation_model.generate(
                **inputs,
                max_new_tokens=int(os.environ.get("TRANSLATION_OPUS_MAX_TOKENS", "512")),
                num_beams=int(os.environ.get("TRANSLATION_OPUS_BEAMS", "1")),
            )
        return tokenizer.decode(generated[0], skip_special_tokens=True)




class M2m100Engine:
    """M2M100 418M CPU 直连适配器；用于 ja/ko↔zh 的 CPU fallback。"""

    name = "m2m100"

    def __init__(self) -> None:
        self._tokenizer = None
        self._model = None
        self._lock = None

    def _ensure(self) -> None:
        if self._model is not None:
            return
        import threading
        import torch
        from transformers import M2M100ForConditionalGeneration, M2M100Tokenizer

        if self._lock is None:
            self._lock = threading.Lock()
        with self._lock:
            if self._model is not None:
                return
            path = os.environ.get(
                "TRANSLATION_M2M100_MODEL_PATH", "/models/translation/m2m100-418M")
            torch.set_num_threads(max(1, int(os.environ.get("TRANSLATION_M2M100_THREADS", "4"))))
            self._tokenizer = M2M100Tokenizer.from_pretrained(path)
            self._model = M2M100ForConditionalGeneration.from_pretrained(path)
            # 避免 Transformers 同时看到 max_length 与 max_new_tokens 而告警。
            self._model.generation_config.max_length = None
            self._model.eval()

    def translate(self, text: str, source: str, target: str, model: str,
                  quality_profile: str | None = None, base_url: str | None = None,
                  glossary: dict[str, str] | None = None) -> str:
        """M2M100 直连翻译；未知 token 交由上层 fallback。"""
        self._ensure()
        import torch

        source_code = _m2m100_language(source)
        target_code = _m2m100_language(target)
        self._tokenizer.src_lang = source_code
        batch = self._tokenizer(text, return_tensors="pt")
        with torch.no_grad():
            generated = self._model.generate(
                **batch,
                forced_bos_token_id=self._tokenizer.get_lang_id(target_code),
                max_new_tokens=int(os.environ.get("TRANSLATION_M2M100_MAX_TOKENS", "256")),
            )
        translated = self._tokenizer.batch_decode(
            generated, skip_special_tokens=True)[0].strip()
        if "<unk>" in translated:
            raise TranslationError("M2M100_UNKNOWN_TOKEN", "M2M100 produced unknown tokens", 500)
        if glossary:
            for source_text, target_text in glossary.items():
                translated = translated.replace(source_text, target_text)
        return translated


def _m2m100_language(language: str) -> str:
    value = (language or "").replace("_", "-").lower()
    if value.startswith("zh"):
        return "zh"
    if value.startswith("ja"):
        return "ja"
    if value.startswith("ko"):
        return "ko"
    if value.startswith("en"):
        return "en"
    if value.startswith("fr"):
        return "fr"
    if value.startswith("de"):
        return "de"
    if value.startswith("es"):
        return "es"
    if value.startswith("pt"):
        return "pt"
    if value.startswith("ru"):
        return "ru"
    if value.startswith("ar"):
        return "ar"
    if value.startswith("ca"):
        return "ca"
    if value.startswith("fi"):
        return "fi"
    if value.startswith("hu"):
        return "hu"
    if value.startswith("ro"):
        return "ro"
    if value.startswith("sk"):
        return "sk"
    if value.startswith("sl"):
        return "sl"
    if value.startswith("sq"):
        return "sq"
    if value.startswith("sr"):
        return "sr"
    if value.startswith("lb"):
        return "lb"
    raise ValueError(f"unsupported M2M100 language: {language}")


def build_engine(name: str) -> TranslationEngine:
    """按 manifest 构建引擎。"""
    if name == "argos":
        return ArgosEngine()
    if name == "opus":
        return OpusMtEngine()
    if name == "llm":
        return LlmMtEngine()
    if name == "m2m100":
        return M2m100Engine()
    raise ValueError(f"unknown translation engine: {name}")
