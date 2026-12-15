"""翻译服务 HTTP 入口。"""

from __future__ import annotations

import logging
import threading
import time
import uuid
from contextlib import asynccontextmanager
from typing import Literal

from fastapi import FastAPI, Request
from fastapi.responses import JSONResponse, Response
from prometheus_client import CONTENT_TYPE_LATEST, Counter, Gauge, Histogram, generate_latest
from pydantic import BaseModel, Field

from translation_service.detect import detect_language
from translation_service.errors import TranslationError
from translation_service.feedback import FeedbackStore
from translation_service.jobs import (
    JOB_SUCCEEDED, JobRunner, MemoryJobStore, RedisJobStore, public_job,
)
from translation_service.languages import canonical_language, language_name
from translation_service.logging_config import configure_logging
from translation_service.manifest import load_manifest
from translation_service.manager import ModelManager
from translation_service.settings import TranslationSettings

logger = logging.getLogger(__name__)
settings = TranslationSettings()

REQUESTS = Counter(
    "translation_requests_total", "翻译请求数",
    ["source", "target", "mode", "effective_mode", "engine", "fallback", "status"])
LATENCY = Histogram(
    "translation_request_seconds", "翻译请求耗时",
    ["source", "target", "mode", "effective_mode", "engine", "fallback"])
INFLIGHT = Gauge("translation_inflight_requests", "正在执行的翻译请求数")
QUEUE = Gauge("translation_queue_depth", "等待执行的翻译请求数")
QUEUE_WAIT = Histogram("translation_queue_wait_seconds", "翻译请求排队等待耗时")
SEMAPHORE = threading.BoundedSemaphore(max(1, settings.max_concurrent_requests))


class DetectRequest(BaseModel):
    """语言检测请求；最多检测前 2000 字符。"""

    text: str = Field(default="", max_length=5000)


class FeedbackRequest(BaseModel):
    """译文质量反馈；不接收原文/译文，避免敏感文本入库。"""

    requestId: str | None = Field(default=None, max_length=64)
    sourceLang: str = Field(min_length=1, max_length=32)
    targetLang: str = Field(min_length=1, max_length=32)
    route: Literal["direct", "pivot", "identity"] = "direct"
    via: str | None = Field(default=None, max_length=32)
    modeRequested: str = Field(default="auto", pattern="^(auto|fast|standard|high)$")
    modeEffective: str = Field(default="standard", pattern="^(fast|standard|high)$")
    engine: str = Field(min_length=1, max_length=128)
    glossary: str | None = Field(default=None, max_length=64)
    qualityStatus: Literal["enabled", "degraded", "disabled"] = "enabled"
    fallbackUsed: bool = False
    issue: Literal["meaning", "terminology", "grammar", "format", "other"]
    note: str = Field(default="", max_length=500)


class TranslateRequest(BaseModel):
    """翻译请求。"""

    text: str = Field(min_length=1)
    sourceLang: str = Field(min_length=1)
    targetLang: str = Field(min_length=1)
    mode: str = Field(default="auto", pattern="^(auto|fast|standard|high)$")
    allowFallback: bool = False
    allowPivot: bool = True
    glossary: str | None = Field(default=None, max_length=64)


def _ok(data: object) -> dict:
    return {"code": 0, "message": "成功", "data": data}


def _error(code: str, message: str) -> dict:
    return {"code": 50000, "message": message, "data": {"errorCode": code}}


def create_app(manager: ModelManager | None = None,
               feedback_store: FeedbackStore | None = None) -> FastAPI:
    """构建应用；测试可注入 manager 和反馈存储。"""
    app = FastAPI(title="maas-translation-service")
    app.state.manager = manager
    app.state.feedback_store = feedback_store or FeedbackStore(settings.feedback_path)

    def job_store():
        """优先 Redis；未配置/不可用时降级为进程内 store。"""
        if settings.redis_url:
            try:
                return RedisJobStore(settings.redis_url, settings.job_ttl_seconds)
            except Exception as exc:  # noqa: BLE001 - 不阻断同步翻译
                logger.warning("event=translation.job_store fallback=memory err=%s", exc)
        return MemoryJobStore(settings.job_ttl_seconds)

    @asynccontextmanager
    async def lifespan(_: FastAPI):
        if app.state.manager is None:
            entries = load_manifest(settings.manifest_path)
            app.state.manager = ModelManager(entries, settings)
        app.state.manager.startup()
        app.state.job_runner = JobRunner(
            app.state.manager, job_store(), SEMAPHORE,
            settings.queue_timeout_seconds,
            settings.job_gpu_deadline_seconds,
            settings.job_cpu_fallback_enabled)
        yield

    app.router.lifespan_context = lifespan

    @app.get("/healthz/live")
    async def live() -> dict:
        return {"status": "ok"}

    @app.get("/healthz/ready")
    async def ready() -> JSONResponse:
        manager_instance: ModelManager = app.state.manager
        if manager_instance is None or not manager_instance.ready:
            return JSONResponse(status_code=503, content={"status": "model_not_ready"})
        return JSONResponse(content={"status": "ready"})

    @app.get("/metrics")
    async def metrics() -> Response:
        return Response(generate_latest(), media_type=CONTENT_TYPE_LATEST)

    @app.post("/api/v1/translation/feedback")
    def feedback(request: FeedbackRequest) -> dict:
        """记录译文质量反馈；只保存元数据和可选说明。"""
        source = canonical_language(request.sourceLang)
        target = canonical_language(request.targetLang)
        if source is None or target is None:
            raise TranslationError("UNSUPPORTED_LANG_PAIR", "不支持的反馈语言", 400)
        payload = request.model_dump(exclude={"sourceLang", "targetLang", "note"})
        payload.update({
            "sourceLang": source,
            "targetLang": target,
            "note": request.note.strip(),
        })
        store: FeedbackStore = app.state.feedback_store
        try:
            feedback_id = store.append(payload)
        except OSError as exc:
            logger.exception("event=translation.feedback status=error")
            raise TranslationError("FEEDBACK_UNAVAILABLE", "反馈暂不可写入", 503) from exc
        logger.info(
            "event=translation.feedback feedbackId=%s pair=%s->%s route=%s issue=%s",
            feedback_id, source, target, request.route, request.issue)
        return _ok({"feedbackId": feedback_id})

    @app.post("/api/v1/translation/detect")
    async def detect(request: DetectRequest) -> dict:
        """轻量检测源语言；低置信度返回 reliable=false。"""
        return _ok(detect_language(request.text[:2000]).to_dict())

    @app.get("/api/v1/translation/glossaries")
    async def glossaries() -> dict:
        """返回可选术语表 profile。"""
        manager_instance: ModelManager = app.state.manager
        data = manager_instance.glossaries() if manager_instance else []
        default = manager_instance.default_glossary if manager_instance else ""
        return _ok({"glossaries": data, "default": default})

    @app.get("/api/v1/translation/languages")
    async def languages() -> dict:
        manager_instance: ModelManager = app.state.manager
        data = manager_instance.languages() if manager_instance else []
        for item in data:
            item["name"] = language_name(item["code"])
        return _ok({"languages": data})

    @app.middleware("http")
    async def security_headers(request: Request, call_next):
        """翻译响应不缓存，避免跨用户复用敏感文本。"""
        response = await call_next(request)
        if request.url.path.startswith("/api/v1/translation/"):
            response.headers["Cache-Control"] = "no-store"
            response.headers["X-Content-Type-Options"] = "nosniff"
        return response

    @app.post("/api/v1/translation/translate")
    def translate(request: TranslateRequest, http_request: Request, response: Response) -> dict:
        # 同步端点由 FastAPI 线程池执行，避免阻塞健康检查和指标端点。
        request_id = http_request.headers.get("X-Request-Id") or uuid.uuid4().hex
        response.headers["X-Request-Id"] = request_id
        manager_instance: ModelManager = app.state.manager
        if manager_instance is None or not manager_instance.ready:
            raise TranslationError("MODEL_NOT_READY", "翻译模型正在初始化", 503)
        queued_started = time.perf_counter()
        QUEUE.inc()
        acquired = SEMAPHORE.acquire(timeout=settings.queue_timeout_seconds)
        QUEUE.dec()
        if not acquired:
            raise TranslationError("QUEUE_TIMEOUT", "翻译请求排队超时", 503)
        QUEUE_WAIT.observe(time.perf_counter() - queued_started)
        INFLIGHT.inc()
        started = time.perf_counter()
        result = None
        try:
            result = manager_instance.translate(
                request.text, request.sourceLang, request.targetLang,
                mode=request.mode, allow_fallback=request.allowFallback,
                request_id=request_id, allow_pivot=request.allowPivot,
                glossary=request.glossary)
        except TranslationError as exc:
            REQUESTS.labels(request.sourceLang, request.targetLang, request.mode,
                            "unknown", "unknown", "false", "error").inc()
            logger.warning(
                "event=translation.request requestId=%s source=%s target=%s mode=%s "
                "status=error code=%s durationMs=%s",
                request_id, request.sourceLang, request.targetLang, request.mode, exc.code,
                round((time.perf_counter() - started) * 1000))
            raise
        finally:
            INFLIGHT.dec()
            SEMAPHORE.release()
        elapsed = round((time.perf_counter() - started) * 1000, 1)
        fallback = str(result.fallback_used).lower()
        REQUESTS.labels(result.source, result.target, result.mode_requested,
                        result.mode_effective, result.engine, fallback, "ok").inc()
        LATENCY.labels(result.source, result.target, result.mode_requested,
                       result.mode_effective, result.engine, fallback).observe(elapsed / 1000)
        logger.info(
            "event=translation.request requestId=%s source=%s target=%s mode=%s "
            "modeEffective=%s route=%s via=%s engine=%s fallback=%s attempts=%s "
            "quality=%s status=ok durationMs=%s",
            request_id, result.source, result.target, result.mode_requested,
            result.mode_effective, result.route, result.via or "-", result.engine,
            fallback, len(result.attempts), result.quality_status, elapsed)
        return _ok({
            "requestId": request_id,
            "translatedText": result.text,
            "sourceLang": result.source,
            "targetLang": result.target,
            "engine": result.engine,
            "qualityStatus": result.quality_status,
            "modeRequested": result.mode_requested,
            "modeEffective": result.mode_effective,
            "glossary": request.glossary or (
                manager_instance.default_glossary if manager_instance else ""),
            "route": result.route,
            "via": result.via,
            "fallbackUsed": result.fallback_used,
            "fallbackChain": [
                {
                    "engine": attempt.engine,
                    "route": attempt.route,
                    "hop": attempt.hop,
                    "status": attempt.status,
                    "errorCode": attempt.error_code,
                    "durationMs": attempt.duration_ms,
                }
                for attempt in result.attempts
            ],
            "charCount": len(request.text),
            "processingTimeMs": elapsed,
        })

    @app.post("/api/v1/translation/jobs", status_code=202)
    def create_job(request: TranslateRequest, http_request: Request) -> dict:
        """提交异步翻译 job；立即返回 jobId。"""
        runner: JobRunner = app.state.job_runner
        key = http_request.headers.get("Idempotency-Key", "").strip()
        job = runner.submit(request.model_dump(), key)
        return _ok({
            "jobId": job["jobId"],
            "status": job["status"],
            "pollUrl": f"/api/v1/translation/jobs/{job['jobId']}",
            "createdAt": job.get("createdAt"),
        })

    @app.get("/api/v1/translation/jobs/{job_id}")
    def get_job(job_id: str) -> dict:
        """查询异步翻译 job 状态/结果。"""
        runner: JobRunner = app.state.job_runner
        job = runner.get(job_id)
        if job is None:
            raise TranslationError("JOB_NOT_FOUND", "翻译任务不存在", 404)
        return _ok(public_job(job))

    @app.delete("/api/v1/translation/jobs/{job_id}")
    def cancel_job(job_id: str) -> dict:
        """取消异步翻译 job；运行中的任务只标记取消，等待安全返回。"""
        runner: JobRunner = app.state.job_runner
        job = runner.cancel(job_id)
        if job is None:
            raise TranslationError("JOB_NOT_FOUND", "翻译任务不存在", 404)
        return _ok(public_job(job))

    @app.exception_handler(TranslationError)
    async def translation_error(_: Request, exc: TranslationError) -> JSONResponse:
        return JSONResponse(
            status_code=exc.status_code,
            content=_error(exc.code, exc.message),
        )

    return app


app = create_app()


def main() -> None:
    """本地启动。"""
    configure_logging()
    import uvicorn  # noqa: PLC0415

    uvicorn.run(app, host=settings.host, port=settings.port,
                log_config=None, access_log=False)


if __name__ == "__main__":
    main()
