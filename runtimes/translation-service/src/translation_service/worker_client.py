"""translation-service 到 Worker 的内部 HTTP 客户端。"""

from __future__ import annotations

import logging

import httpx

from translation_service.errors import TranslationError

logger = logging.getLogger(__name__)


class WorkerClient:
    """调用独立 worker 执行单次引擎翻译；不负责路由和 fallback。"""

    def __init__(self, base_url: str, timeout_seconds: float = 60.0,
                 transport: httpx.BaseTransport | None = None) -> None:
        self._client = httpx.Client(
            base_url=base_url.rstrip("/"),
            timeout=timeout_seconds,
            transport=transport,
        )

    def translate(self, text: str, source: str, target: str, model: str,
                  engine: str, quality_profile: str | None = None,
                  base_url: str | None = None,
                  glossary: dict[str, str] | None = None) -> str:
        """调用 worker；把 HTTP 错误还原成 TranslationError 供上层 fallback。"""
        try:
            response = self._client.post("/api/v1/translation-worker/translate", json={
                "text": text,
                "source": source,
                "target": target,
                "engine": engine,
                "model": model,
                "quality_profile": quality_profile,
                "base_url": base_url,
                "glossary": glossary,
            })
        except httpx.RequestError as exc:
            logger.warning("event=translation.worker unavailable engine=%s error=%s",
                           engine, exc)
            raise TranslationError("WORKER_UNAVAILABLE", "翻译 worker 暂不可用", 503) from exc
        if response.status_code >= 400:
            code = "WORKER_ERROR"
            message = "翻译 worker 执行失败"
            try:
                data = response.json().get("data") or {}
                code = str(data.get("errorCode") or code)
                message = str(response.json().get("message") or message)
            except (ValueError, AttributeError):
                pass
            raise TranslationError(code, message, response.status_code)
        try:
            payload = response.json().get("data") or {}
            translated = payload.get("translatedText")
        except (ValueError, AttributeError) as exc:
            raise TranslationError("WORKER_BAD_RESPONSE", "翻译 worker 响应无效", 502) from exc
        if not isinstance(translated, str):
            raise TranslationError("WORKER_BAD_RESPONSE", "翻译 worker 响应为空", 502)
        return translated
