"""TTS worker HTTP 入口。"""

from __future__ import annotations

import asyncio
import logging
import time
from contextlib import asynccontextmanager

import httpx
from fastapi import FastAPI, HTTPException
from pydantic import BaseModel

from speech_tts_worker.engine import KokoroEngine, TextTooLong, VoiceNotFound
from speech_tts_worker.logging_config import configure_logging
from speech_tts_worker.jobs import JobStore, TtsJob
from speech_tts_worker.piper_engine import PiperEngine
from speech_tts_worker.settings import TtsSettings

logger = logging.getLogger(__name__)
settings = TtsSettings()
kokoro = KokoroEngine(settings)
piper = PiperEngine(settings) if settings.piper_enabled else None
store = JobStore(settings.job_store_ttl_seconds, settings.max_jobs)

_active_jobs = 0
_last_activity = time.monotonic()
_model_lock = asyncio.Lock()
_job_semaphore = asyncio.Semaphore(max(1, settings.max_concurrent_jobs))


def engine_for(voice_id: str):
    """按音色选择引擎；Piper 音色优先。"""
    if piper is not None and voice_id in piper.voices:
        return piper
    return kokoro


def is_ready() -> bool:
    """模型当前已加载。"""
    return kokoro.ready or (piper is not None and piper.ready)


def is_available() -> bool:
    """服务可用；空闲卸载后仍为 True。"""
    return kokoro.available or (piper is not None and piper.available)


class SubmitRequest(BaseModel):
    """任务提交请求。"""

    jobId: str
    text: str
    voiceId: str = "zf_001"
    requestId: str | None = None
    traceId: str | None = None
    speed: float = 1.0
    outputUrl: str


class JobResponse(BaseModel):
    """任务状态响应。"""

    jobId: str
    status: str
    audioSeconds: float | None = None
    outputBytes: int | None = None
    outputSha256: str | None = None
    errorCode: str | None = None
    errorMessage: str | None = None


@asynccontextmanager
async def lifespan(_: FastAPI):
    """启动加载与预热，并启动空闲卸载协程；失败由 readyz 反映。"""
    try:
        await _ensure_models()
    except Exception:  # noqa: BLE001 - 启动失败由 readyz 暴露
        logger.exception("[SPEECH TTS WORKER] model load failed")
    idle_task = asyncio.create_task(_idle_unload_loop())
    try:
        yield
    finally:
        idle_task.cancel()
        try:
            await idle_task
        except asyncio.CancelledError:
            pass


def _idle_interval(ttl_seconds: int) -> int:
    """空闲检查间隔：最多 60 秒，至少 1 秒；0 表示禁用。"""
    if ttl_seconds <= 0:
        return 0
    return max(1, min(60, ttl_seconds // 2))


def _piper_required() -> bool:
    """Piper 仅在配置了音色文件时才要求加载。"""
    return piper is not None and bool(piper.voices)


async def _ensure_models() -> None:
    """按需加载并预热 Kokoro/Piper；并发请求只触发一次加载。"""
    piper_loaded = not _piper_required() or (piper.ready and piper.available)
    if kokoro.ready and kokoro.available and piper_loaded:
        return
    async with _model_lock:
        piper_loaded = not _piper_required() or (piper.ready and piper.available)
        if kokoro.ready and kokoro.available and piper_loaded:
            return
        if kokoro.ready and not kokoro.available:
            await asyncio.to_thread(kokoro.unload)
        if not kokoro.ready:
            await asyncio.to_thread(kokoro.load)
            await asyncio.to_thread(kokoro.warmup)
            kokoro.mark_available()
        if piper is not None and _piper_required():
            if piper.ready and not piper.available:
                await asyncio.to_thread(piper.unload)
            if not piper.ready:
                await asyncio.to_thread(piper.load)
                await asyncio.to_thread(piper.warmup)
                piper.mark_available()
        global _last_activity
        _last_activity = time.monotonic()
        logger.info("[SPEECH TTS WORKER] event=tts.model.loaded kokoro=%s piper=%s threads=%s",
                    kokoro.ready, piper is not None and piper.ready, settings.cpu_threads)


def _begin_activity() -> None:
    """任务开始：阻止空闲卸载并刷新最近使用时间。"""
    global _active_jobs, _last_activity
    _active_jobs += 1
    _last_activity = time.monotonic()


def _end_activity() -> None:
    """任务结束：允许后续空闲卸载。"""
    global _active_jobs, _last_activity
    _active_jobs = max(0, _active_jobs - 1)
    _last_activity = time.monotonic()


async def _idle_unload_loop() -> None:
    """空闲超过 TTL 且无任务时卸载模型，降低 TTS 常驻内存。"""
    ttl = settings.idle_unload_seconds
    interval = _idle_interval(ttl)
    if interval <= 0:
        return
    while True:
        await asyncio.sleep(interval)
        if _active_jobs or not is_ready():
            continue
        async with _model_lock:
            if _active_jobs or not is_ready():
                continue
            if time.monotonic() - _last_activity < ttl:
                continue
            await asyncio.to_thread(kokoro.unload)
            if piper is not None:
                await asyncio.to_thread(piper.unload)
            logger.info("[SPEECH TTS WORKER] model unloaded idleSeconds=%s", ttl)


app = FastAPI(title="maas-speech-tts-worker", lifespan=lifespan)


@app.get("/healthz/live")
async def live() -> dict:
    """进程存活。"""
    return {"status": "ok"}


@app.get("/readyz")
async def ready() -> dict:
    """服务可用；空闲卸载后仍为 ready，下一次请求会重新加载。"""
    if not is_available():
        raise HTTPException(status_code=503, detail="model unavailable")
    return {"status": "ready", "loaded": is_ready()}


@app.get("/v1/engines")
async def engines() -> list[dict]:
    """引擎描述（最小）。"""
    result = [{
        "engineId": "kokoro-82m-zh",
        "engineVersion": "kokoro-0.9.4",
        "status": "active" if kokoro.available else "starting",
        "loaded": kokoro.ready,
        "device": "cpu",
        "cpuThreads": settings.cpu_threads,
        "maxChars": settings.max_chars,
        "voices": sorted(kokoro.VOICES),
    }]
    if piper is not None:
        result.append({
            "engineId": "piper",
            "engineVersion": "piper-tts-1.8.0",
            "status": "active" if piper.available else "starting",
            "loaded": piper.ready,
            "device": "cpu",
            "maxChars": settings.max_chars,
            "voices": sorted(piper.voices),
        })
    return result


@app.post("/v1/tts/jobs", status_code=202)
async def submit(request: SubmitRequest) -> JobResponse:
    """提交 TTS 任务；同一 jobId 幂等；模型空闲卸载后自动重载。"""
    job = store.create(request.jobId, request.requestId, request.traceId)
    is_new = job.status == "queued" and job.output_sha256 is None and job.error_code is None
    if is_new:
        _begin_activity()
        try:
            await _ensure_models()
            selected = engine_for(request.voiceId)
            if not selected.ready:
                raise RuntimeError("voice engine not loaded")
        except Exception as exc:  # noqa: BLE001 - 任务边界
            _end_activity()
            job.status, job.error_code, job.error_message = (
                "failed", "TTS_MODEL_LOAD_FAILED", str(exc)[:500])
            raise HTTPException(status_code=503, detail="model load failed") from exc
        logger.info("[SPEECH TTS WORKER] event=tts.job.submitted jobId=%s voiceId=%s chars=%s requestId=%s traceId=%s",
                    request.jobId, request.voiceId, len(request.text),
                    request.requestId, request.traceId)
        asyncio.create_task(_run(job, request))
    return JobResponse(**job.snapshot())


@app.get("/v1/tts/jobs/{job_id}")
async def get(job_id: str) -> JobResponse:
    """查询任务。"""
    job = store.get(job_id)
    if job is None:
        raise HTTPException(status_code=404, detail="job not found")
    return JobResponse(**job.snapshot())


@app.post("/v1/tts/jobs/{job_id}/cancel")
async def cancel(job_id: str) -> JobResponse:
    """取消任务。"""
    job = store.cancel(job_id)
    if job is None:
        raise HTTPException(status_code=404, detail="job not found")
    return JobResponse(**job.snapshot())


async def _run(job: TtsJob, request: SubmitRequest) -> None:
    """合成并上传；原文只在内存，不落库/日志。"""
    job.status = "running"
    started = time.monotonic()
    logger.info("[SPEECH TTS WORKER] event=tts.job.started jobId=%s voiceId=%s chars=%s requestId=%s traceId=%s",
                job.job_id, request.voiceId, len(request.text), request.requestId, request.traceId)
    try:
        selected = engine_for(request.voiceId)
        async with _job_semaphore:
            speech = await asyncio.wait_for(
                asyncio.to_thread(selected.synthesize, request.text, request.voiceId, request.speed),
                timeout=settings.job_timeout_seconds)
        if job.cancel_requested:
            job.status = "cancelled"
            return
        await _upload(request.outputUrl, speech.wav)
        if job.cancel_requested:
            job.status = "cancelled"
            return
        job.audio_seconds = speech.audio_seconds
        job.output_bytes = len(speech.wav)
        job.output_sha256 = speech.sha256
        job.status = "succeeded"
        logger.info("[SPEECH TTS WORKER] event=tts.job.completed jobId=%s voiceId=%s "
                    "durationMs=%s audioSeconds=%s bytes=%s",
                    job.job_id, request.voiceId, round((time.monotonic() - started) * 1000),
                    speech.audio_seconds, len(speech.wav))
    except TextTooLong as exc:
        job.status, job.error_code, job.error_message = "failed", "TEXT_TOO_LONG", str(exc)
    except VoiceNotFound as exc:
        job.status, job.error_code, job.error_message = "failed", "VOICE_NOT_FOUND", str(exc)
        logger.warning("[SPEECH TTS WORKER] event=tts.job.failed jobId=%s code=%s",
                       job.job_id, job.error_code)
    except asyncio.TimeoutError:
        job.status, job.error_code, job.error_message = "failed", "JOB_TIMEOUT", "语音合成超时"
        logger.warning("[SPEECH TTS WORKER] event=tts.job.timeout jobId=%s durationMs=%s",
                       job.job_id, round((time.monotonic() - started) * 1000))
    except Exception as exc:  # noqa: BLE001 - 任务边界
        logger.exception("[SPEECH TTS WORKER] event=tts.job.failed jobId=%s durationMs=%s",
                         job.job_id, round((time.monotonic() - started) * 1000))
        job.status, job.error_code, job.error_message = "failed", "TTS_FAILED", str(exc)[:500]
    finally:
        store.finish(job)
        _end_activity()


async def _upload(output_url: str, wav: bytes) -> None:
    """通过 presigned PUT 上传音频；5xx/超时做有限重试。"""
    last: Exception | None = None
    async with httpx.AsyncClient(timeout=httpx.Timeout(30.0, connect=5.0)) as client:
        for attempt in range(3):
            try:
                response = await client.put(output_url, content=wav,
                                            headers={"Content-Type": "audio/wav"})
                if response.status_code in (200, 201, 204):
                    return
                if response.status_code < 500:
                    raise RuntimeError(f"output upload failed: {response.status_code}")
                last = RuntimeError(f"output upload failed: {response.status_code}")
            except RuntimeError:
                raise
            except Exception as exc:  # noqa: BLE001 - 网络/超时可重试
                last = exc
            if attempt < 2:
                await asyncio.sleep(0.5 * (attempt + 1))
    raise RuntimeError(f"output upload failed: {last}")


if __name__ == "__main__":
    import uvicorn

    configure_logging()
    uvicorn.run("speech_tts_worker.main:app", host="0.0.0.0", port=settings.port,
                log_config=None, access_log=False)
