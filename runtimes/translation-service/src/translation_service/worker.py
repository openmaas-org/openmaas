"""独立翻译 worker：只负责引擎执行，不暴露语言矩阵或业务路由。

translation-service 通过内部 HTTP 调用本服务；worker 可独立扩缩容、
单独限制内存，并按引擎懒加载模型。
"""

from __future__ import annotations

import logging
import os
import threading

from fastapi import FastAPI
from fastapi.responses import JSONResponse
from pydantic import BaseModel, Field

from translation_service.engine import TranslationEngine, build_engine
from translation_service.errors import TranslationError
from translation_service.languages import canonical_language
from translation_service.logging_config import configure_logging
from translation_service.settings import TranslationSettings

logger = logging.getLogger(__name__)
settings = TranslationSettings()


class WorkerTranslateRequest(BaseModel):
    """worker 单次执行请求；由 translation-service 传入已选引擎。"""

    text: str = Field(min_length=1)
    source: str = Field(min_length=1, max_length=32)
    target: str = Field(min_length=1, max_length=32)
    engine: str = Field(min_length=1, max_length=32)
    model: str = Field(min_length=1, max_length=512)
    quality_profile: str | None = Field(default=None, max_length=32)
    base_url: str | None = Field(default=None, max_length=512)
    glossary: dict[str, str] | None = None


class EngineRegistry:
    """按引擎名缓存实例；同一引擎串行执行，避免模型并发写坏状态。"""

    def __init__(self, engines: dict[str, TranslationEngine] | None = None) -> None:
        self._engines = dict(engines or {})
        self._locks: dict[str, threading.Lock] = {}
        self._guard = threading.Lock()

    def translate(self, request: WorkerTranslateRequest) -> str:
        """执行一次翻译。"""
        engine = self._engine(request.engine)
        with self._guard:
            lock = self._locks.setdefault(request.engine, threading.Lock())
        with lock:
            return engine.translate(
                request.text, request.source, request.target, request.model,
                request.quality_profile, request.base_url, request.glossary)

    def _engine(self, name: str) -> TranslationEngine:
        engine = self._engines.get(name)
        if engine is None:
            engine = build_engine(name)
            self._engines[name] = engine
        return engine


def _ok(data: object) -> dict:
    return {"code": 0, "message": "成功", "data": data}


def _error(code: str, message: str) -> dict:
    return {"code": 50000, "message": message, "data": {"errorCode": code}}


def create_worker(engines: dict[str, TranslationEngine] | None = None) -> FastAPI:
    """构建 worker；测试可注入引擎。"""
    app = FastAPI(title="maas-translation-worker")
    registry = EngineRegistry(engines)
    app.state.registry = registry

    @app.get("/healthz/live")
    async def live() -> dict:
        return {"status": "ok"}

    @app.get("/healthz/ready")
    async def ready() -> dict:
        return {"status": "ready"}

    @app.post("/api/v1/translation-worker/translate")
    def translate(request: WorkerTranslateRequest) -> dict:
        """执行引擎翻译；错误码由 translation-service 继续 fallback。"""
        if request.engine == "llm":
            raise TranslationError("INVALID_WORKER_ENGINE", "LLM 由 translation-service 直连", 400)
        source = canonical_language(request.source)
        target = canonical_language(request.target)
        if source is None or target is None:
            raise TranslationError("UNSUPPORTED_LANG_PAIR", "不支持的 worker 语言", 400)
        request = request.model_copy(update={"source": source, "target": target})
        try:
            text = registry.translate(request)
        except TranslationError:
            raise
        except Exception as exc:
            logger.exception(
                "event=translation.worker status=error pair=%s->%s engine=%s",
                source, target, request.engine)
            raise TranslationError("WORKER_TRANSLATION_FAILED", "worker 执行失败", 500) from exc
        logger.info(
            "event=translation.worker status=ok pair=%s->%s engine=%s",
            source, target, request.engine)
        return _ok({"translatedText": text, "engine": request.engine})

    @app.exception_handler(TranslationError)
    async def translation_error(_: object, exc: TranslationError) -> JSONResponse:
        return JSONResponse(status_code=exc.status_code,
                            content=_error(exc.code, exc.message))

    return app


app = create_worker()


def main() -> None:
    """启动 worker。"""
    configure_logging()
    import uvicorn  # noqa: PLC0415

    port = int(os.environ.get("TRANSLATION_WORKER_PORT", "8010"))
    uvicorn.run(app, host=settings.host, port=port, log_config=None, access_log=False)


if __name__ == "__main__":
    main()
