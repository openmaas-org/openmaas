"""ASR worker HTTP 入口。"""

from __future__ import annotations

import asyncio
import logging
import os
import tempfile
import time
from contextlib import asynccontextmanager
from pathlib import Path
from urllib.parse import urlparse

import httpx
from fastapi import FastAPI, HTTPException
from pydantic import BaseModel

from maas_runtime.gpu_lease import GpuLease, GpuLeaseClient
from maas_runtime.qos import QosClient, QosScope
from speech_asr_worker.engine import AudioDecodeError, AudioTooLong, SenseVoiceEngine
from speech_asr_worker.whisper_engine import DetectedLanguage, WhisperEngine
from speech_asr_worker.logging_config import configure_logging
from speech_asr_worker.jobs import AsrJob, JobStore
from speech_asr_worker.settings import AsrSettings

logger = logging.getLogger(__name__)
settings = AsrSettings()
engine = SenseVoiceEngine(settings)
whisper = WhisperEngine(settings) if settings.whisper_enabled else None
store = JobStore(settings.job_store_ttl_seconds, settings.max_jobs)
gpu_lease = GpuLeaseClient(
    base_url=settings.gpu_governor_uri,
    tenant_id=0,
    worker_id=settings.worker_id,
    internal_token=os.getenv("MAAS_INTERNAL_TOKEN", ""),
    max_wait_ms=settings.gpu_lease_max_wait_ms,
    poll_ms=settings.gpu_lease_poll_ms,
    enabled=settings.gpu_lease_enabled,
)
_base_lease: GpuLease | None = None
_model_lease: GpuLease | None = None
qos = QosClient(
    base_url=settings.gpu_qos_uri,
    tenant_id=0,
    worker_id=settings.worker_id,
    internal_token=os.getenv("MAAS_INTERNAL_TOKEN", ""),
    enabled=settings.gpu_qos_enabled,
    ttl_seconds=settings.gpu_qos_ttl_s,
    heartbeat_seconds=settings.gpu_qos_heartbeat_s,
)
_qos_scope = QosScope(node_id=settings.worker_id)

_active_jobs = 0
_last_activity = time.monotonic()
_model_lock = asyncio.Lock()
_job_semaphore = asyncio.Semaphore(max(1, settings.max_concurrent_jobs))


class SubmitRequest(BaseModel):
    """任务提交请求。"""

    jobId: str
    inputUrl: str
    language: str = "zh-CN"
    requestId: str | None = None
    traceId: str | None = None


class DetectRequest(BaseModel):
    """语言探测请求。"""

    inputUrl: str
    requestId: str | None = None
    traceId: str | None = None


class DetectResponse(BaseModel):
    """语言探测响应。"""

    language: str
    probability: float
    audioSeconds: float


class EmptyTranscript(RuntimeError):
    """音频没有可识别语音。"""


class JobResponse(BaseModel):
    """任务状态响应。"""

    jobId: str
    status: str
    transcript: str | None = None
    detectedLanguage: str | None = None
    detectedLanguageProbability: float | None = None
    audioSeconds: float | None = None
    errorCode: str | None = None
    errorMessage: str | None = None


@asynccontextmanager
async def lifespan(_: FastAPI):
    """启动基础租约/模型，并启动空闲卸载与心跳协程。"""
    try:
        await _ensure_base_lease()
        if _uses_gpu():
            async with qos.ahold("asr:startup", "speech-asr-worker",
                                 scope=_qos_scope, priority=settings.gpu_qos_priority,
                                 deadline_ms=settings.gpu_qos_deadline_ms,
                                 reason="model-load"):
                await _ensure_model()
        else:
            await _ensure_model()
    except Exception:  # noqa: BLE001 - 启动失败由 readyz 暴露
        logger.exception("[SPEECH ASR WORKER] model load failed")
    idle_task = asyncio.create_task(_idle_unload_loop())
    heartbeat_task = asyncio.create_task(_gpu_lease_heartbeat_loop())
    try:
        yield
    finally:
        idle_task.cancel()
        heartbeat_task.cancel()
        for task in (idle_task, heartbeat_task):
            try:
                await task
            except asyncio.CancelledError:
                pass
        await _unload_model("shutdown")
        await _release_base_lease("shutdown")


def _idle_interval(ttl_seconds: int) -> int:
    """空闲检查间隔：最多 60 秒，至少 1 秒；0 表示禁用。"""
    if ttl_seconds <= 0:
        return 0
    return max(1, min(60, ttl_seconds // 2))


async def _ensure_whisper() -> None:
    """按需加载 faster-whisper；失败由任务边界返回明确错误。"""
    if whisper is None:
        raise RuntimeError("whisper ASR is disabled")
    if whisper.ready:
        return
    async with _model_lock:
        if not whisper.ready:
            await asyncio.to_thread(whisper.load)


def _uses_gpu() -> bool:
    """当前配置是否实际使用 GPU。"""
    if not settings.device.lower().startswith("cuda"):
        return False
    try:
        import torch  # noqa: PLC0415

        return bool(torch.cuda.is_available())
    except Exception:  # noqa: BLE001 - 依赖缺失时按 CPU 处理
        return False


def _gpu_used_mb() -> int | None:
    """返回 GPU 已用显存 MiB；不可用时返回 None。"""
    try:
        import torch  # noqa: PLC0415

        if not torch.cuda.is_available():
            return None
        free, total = torch.cuda.mem_get_info(0)
        return max(0, (int(total) - int(free)) // (1024 ** 2))
    except Exception:  # noqa: BLE001
        return None


async def _ensure_base_lease() -> None:
    """进程级 CUDA context 基础租约；GPU worker 常驻持有。"""
    global _base_lease
    if _base_lease is not None or not settings.gpu_lease_enabled or not _uses_gpu():
        return
    _base_lease = await asyncio.to_thread(
        gpu_lease.acquire,
        f"worker-base:speech-asr:{settings.worker_id}",
        settings.gpu_base_mb,
        "speech-asr-worker",
        priority=20,
        ttl_seconds=settings.gpu_lease_ttl_s,
        lease_type="WORKER_BASE",
    )
    logger.info("[SPEECH ASR WORKER] event=asr.gpu.base_lease leaseId=%s mb=%s",
                _base_lease.id if _base_lease else None, settings.gpu_base_mb)


async def _acquire_model_lease() -> GpuLease | None:
    """SenseVoice 模型驻留租约。"""
    if not settings.gpu_lease_enabled or not _uses_gpu():
        return None
    lease = await asyncio.to_thread(
        gpu_lease.acquire,
        f"speech-asr:{settings.worker_id}:sensevoice-small",
        settings.gpu_model_mb,
        "speech-asr-worker",
        priority=30,
        ttl_seconds=settings.gpu_lease_ttl_s,
        lease_type="RESIDENCY",
    )
    logger.info("[SPEECH ASR WORKER] event=asr.gpu.model_lease leaseId=%s mb=%s",
                lease.id if lease else None, settings.gpu_model_mb)
    return lease


async def _release_lease(lease: GpuLease | None, reason: str,
                         observed_mb: int | None = None) -> None:
    """释放租约；失败只记录，由 scheduler TTL 兜底。"""
    if lease is None:
        return
    try:
        await asyncio.to_thread(gpu_lease.release, lease, reason, observed_mb)
    except Exception:  # noqa: BLE001 - 不覆盖推理结果
        logger.warning("[SPEECH ASR WORKER] event=asr.gpu.release.failed reason=%s",
                       reason, exc_info=True)


async def _release_model_lease(reason: str, observed_mb: int | None = None) -> None:
    """释放当前模型租约。"""
    global _model_lease
    lease = _model_lease
    _model_lease = None
    await _release_lease(lease, reason, observed_mb)


async def _release_base_lease(reason: str) -> None:
    """释放进程基础租约。"""
    global _base_lease
    lease = _base_lease
    _base_lease = None
    await _release_lease(lease, reason)


async def _gpu_lease_heartbeat_loop() -> None:
    """周期续租基础/模型租约。"""
    interval = max(10, settings.gpu_lease_heartbeat_s)
    while True:
        await asyncio.sleep(interval)
        for lease in (_base_lease, _model_lease):
            if lease is None:
                continue
            try:
                await asyncio.to_thread(
                    gpu_lease.heartbeat, lease, settings.gpu_lease_ttl_s)
            except Exception:  # noqa: BLE001 - TTL 兜底
                logger.warning("[SPEECH ASR WORKER] event=asr.gpu.heartbeat.failed",
                               exc_info=True)


async def _ensure_model() -> None:
    """按需加载并预热模型；并发请求只触发一次加载。"""
    global _model_lease
    if engine.ready and engine.available:
        return
    async with _model_lock:
        if engine.ready and engine.available:
            return
        lease: GpuLease | None = None
        if engine.ready:
            await _unload_model("reload")
        try:
            lease = await _acquire_model_lease()
            await asyncio.to_thread(engine.load)
            await asyncio.to_thread(engine.warmup)
        except Exception:
            await _release_lease(lease, "load failed")
            engine.mark_unavailable()
            raise
        _model_lease = lease
        engine.mark_available()
        global _last_activity
        _last_activity = time.monotonic()
        logger.info("[SPEECH ASR WORKER] event=asr.model.loaded dir=%s device=%s",
                    settings.model_dir, settings.device)


async def _unload_model(reason: str) -> None:
    """卸载模型并释放模型租约。"""
    if not engine.ready:
        await _release_model_lease(reason)
        return
    used_before = _gpu_used_mb()
    await asyncio.to_thread(engine.unload)
    if whisper is not None:
        await asyncio.to_thread(whisper.unload)
    used_after = _gpu_used_mb()
    observed = None
    if used_before is not None and used_after is not None:
        observed = max(0, used_before - used_after)
    await _release_model_lease(reason, observed)
    logger.info("[SPEECH ASR WORKER] event=asr.model.unloaded reason=%s releasedMiB=%s",
                reason, observed)


def _uses_whisper(language: str) -> bool:
    """SenseVoice 覆盖 zh/en/ja/ko/yue；其他试用语言与 auto 走 Whisper。"""
    value = (language or "").lower()
    return not value.startswith(("zh", "en", "ja", "ko", "yue"))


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
    """空闲超过 TTL 且无任务时卸载模型，降低 ASR 常驻内存。"""
    ttl = settings.idle_unload_seconds
    interval = _idle_interval(ttl)
    if interval <= 0:
        return
    while True:
        await asyncio.sleep(interval)
        if _active_jobs or not engine.ready:
            continue
        async with _model_lock:
            if _active_jobs or not engine.ready:
                continue
            if time.monotonic() - _last_activity < ttl:
                continue
            await _unload_model("idle_ttl")
            logger.info("[SPEECH ASR WORKER] event=asr.model.unloaded idleSeconds=%s", ttl)


app = FastAPI(title="maas-speech-asr-worker", lifespan=lifespan)


@app.get("/healthz/live")
async def live() -> dict:
    """进程存活。"""
    return {"status": "ok"}


@app.get("/readyz")
async def ready() -> dict:
    """服务可用；空闲卸载后仍为 ready，下一次请求会重新加载。"""
    if not engine.available:
        raise HTTPException(status_code=503, detail="model unavailable")
    return {"status": "ready", "loaded": engine.ready}


@app.get("/v1/engines")
async def engines() -> list[dict]:
    """引擎描述（最小）。"""
    result = [{
        "engineId": "sensevoice-small",
        "engineVersion": "funasr-1.4.16",
        "status": "active" if engine.available else "starting",
        "loaded": engine.ready,
        "device": settings.device,
        "maxAudioSeconds": settings.max_audio_seconds,
        "languages": ["zh-CN", "en", "ja", "ko", "yue"],
    }]
    if whisper is not None:
        result.append({
            "engineId": "faster-whisper",
            "engineVersion": "faster-whisper",
            "status": "active" if whisper.ready else "starting",
            "loaded": whisper.ready,
            "device": settings.whisper_device,
            "maxAudioSeconds": settings.max_audio_seconds,
            "languages": ["auto"],
        })
    return result


@app.post("/v1/asr/detect", response_model=DetectResponse)
async def detect_language(request: DetectRequest) -> DetectResponse:
    """仅探测已上传音频的语言；失败由 Java 服务降级为不展示探测结果。"""
    temp = AsrJob(job_id="detect-" + str(time.time_ns()), language="auto",
                  request_id=request.requestId, trace_id=request.traceId)
    path = ""
    try:
        if whisper is None:
            raise RuntimeError("whisper ASR is disabled")
        path = await _download(temp, request.inputUrl)
        await _ensure_whisper()
        result: DetectedLanguage = await asyncio.wait_for(
            asyncio.to_thread(whisper.detect_language, path),
            timeout=settings.job_timeout_seconds)
        logger.info("[SPEECH ASR WORKER] event=asr.detect language=%s probability=%.3f",
                    result.language, result.probability)
        return DetectResponse(language=result.language,
                              probability=result.probability,
                              audioSeconds=result.audio_seconds)
    finally:
        if path:
            Path(path).unlink(missing_ok=True)


@app.post("/v1/asr/jobs", status_code=202)
async def submit(request: SubmitRequest) -> JobResponse:
    """提交转写任务；同一 jobId 幂等；模型空闲卸载后自动重载。"""
    job = store.create(request.jobId, request.language,
                          request.requestId, request.traceId)
    is_new = job.status == "queued" and job.transcript is None and job.error_code is None
    if is_new:
        _begin_activity()
        try:
            if _uses_gpu():
                async with qos.ahold(f"asr:load:{job.job_id}", "speech-asr-worker",
                                     scope=_qos_scope, priority=settings.gpu_qos_priority,
                                     deadline_ms=settings.gpu_qos_deadline_ms,
                                     reason="model-load"):
                    await _ensure_model()
            else:
                await _ensure_model()
        except Exception as exc:  # noqa: BLE001 - 任务边界
            _end_activity()
            job.status, job.error_code, job.error_message = (
                "failed", "ASR_MODEL_LOAD_FAILED", str(exc)[:500])
            raise HTTPException(status_code=503, detail="model load failed") from exc
        logger.info("[SPEECH ASR WORKER] event=asr.job.submitted jobId=%s language=%s requestId=%s traceId=%s",
                    request.jobId, request.language, request.requestId, request.traceId)
        asyncio.create_task(_run(job, request.inputUrl))
    return JobResponse(**job.snapshot())


@app.get("/v1/asr/jobs/{job_id}")
async def get(job_id: str) -> JobResponse:
    """查询任务。"""
    job = store.get(job_id)
    if job is None:
        raise HTTPException(status_code=404, detail="job not found")
    return JobResponse(**job.snapshot())


@app.post("/v1/asr/jobs/{job_id}/cancel")
async def cancel(job_id: str) -> JobResponse:
    """取消任务。"""
    job = store.cancel(job_id)
    if job is None:
        raise HTTPException(status_code=404, detail="job not found")
    return JobResponse(**job.snapshot())


async def _run(job: AsrJob, input_url: str) -> None:
    """按语言选择是否持有 GPU demand，再执行转写。"""
    if _uses_gpu() and not _uses_whisper(job.language):
        async with qos.ahold(f"asr:job:{job.job_id}", "speech-asr-worker",
                             scope=_qos_scope, priority=settings.gpu_qos_priority,
                             deadline_ms=settings.gpu_qos_deadline_ms,
                             reason="user-request"):
            await _run_inner(job, input_url)
    else:
        await _run_inner(job, input_url)


async def _run_inner(job: AsrJob, input_url: str) -> None:
    """下载输入、转写并写回状态。"""
    job.status = "running"
    path = ""
    started = time.monotonic()
    logger.info("[SPEECH ASR WORKER] event=asr.job.started jobId=%s language=%s requestId=%s traceId=%s",
                job.job_id, job.language, job.request_id, job.trace_id)
    try:
        path = await _download(job, input_url)
        if job.cancel_requested:
            job.status = "cancelled"
            return
        async with _job_semaphore:
            if _uses_whisper(job.language):
                result = await _transcribe_whisper(path, job.language, vad_filter=True)
                if not result.text.strip():
                    logger.info("[SPEECH ASR WORKER] event=asr.job.retry_no_vad jobId=%s",
                                job.job_id)
                    result = await _transcribe_whisper(path, job.language, vad_filter=False)
            else:
                result = await asyncio.wait_for(
                    asyncio.to_thread(engine.transcribe, path, job.language),
                    timeout=settings.job_timeout_seconds)
                if not result.text.strip():
                    # 显式语言失败时自动兜底一次，避免用户选错语言后得到空结果。
                    logger.info("[SPEECH ASR WORKER] event=asr.job.fallback_auto jobId=%s language=%s",
                                job.job_id, job.language)
                    result = await _transcribe_whisper(path, "auto", vad_filter=True)
                    if not result.text.strip():
                        result = await _transcribe_whisper(path, "auto", vad_filter=False)
        if job.cancel_requested:
            job.status = "cancelled"
            return
        if not result.text.strip():
            raise EmptyTranscript("未识别到有效语音，请更换语言或重新录制")
        job.transcript = result.text.strip()
        job.detected_language = getattr(result, "detected_language", None) or job.language
        job.detected_language_probability = getattr(
            result, "detected_language_probability", None)
        job.audio_seconds = result.audio_seconds
        job.status = "succeeded"
        logger.info("[SPEECH ASR WORKER] event=asr.job.completed jobId=%s "
                    "language=%s detected=%s probability=%s engine=%s durationMs=%s "
                    "audioSeconds=%s requestId=%s traceId=%s",
                    job.job_id, job.language, job.detected_language,
                    job.detected_language_probability,
                    "whisper" if _uses_whisper(job.language) else "sensevoice",
                    round((time.monotonic() - started) * 1000), result.audio_seconds,
                    job.request_id, job.trace_id)
    except AudioTooLong as exc:
        job.status, job.error_code, job.error_message = "failed", "AUDIO_TOO_LONG", str(exc)
    except AudioDecodeError as exc:
        job.status, job.error_code, job.error_message = "failed", "AUDIO_DECODE_FAILED", str(exc)
        logger.warning("[SPEECH ASR WORKER] event=asr.job.failed jobId=%s code=%s durationMs=%s",
                       job.job_id, job.error_code, round((time.monotonic() - started) * 1000))
    except EmptyTranscript as exc:
        job.status, job.error_code, job.error_message = "failed", "ASR_NO_SPEECH", str(exc)
        logger.warning("[SPEECH ASR WORKER] event=asr.job.failed jobId=%s code=%s",
                       job.job_id, job.error_code)
    except asyncio.TimeoutError:
        job.status, job.error_code, job.error_message = "failed", "JOB_TIMEOUT", "语音识别超时"
        logger.warning("[SPEECH ASR WORKER] event=asr.job.timeout jobId=%s durationMs=%s",
                       job.job_id, round((time.monotonic() - started) * 1000))
    except Exception as exc:  # noqa: BLE001 - 任务边界
        logger.exception("[SPEECH ASR WORKER] event=asr.job.failed jobId=%s durationMs=%s",
                         job.job_id, round((time.monotonic() - started) * 1000))
        job.status, job.error_code, job.error_message = "failed", "ASR_FAILED", str(exc)[:500]
    finally:
        if path:
            Path(path).unlink(missing_ok=True)
        store.finish(job)
        _end_activity()


async def _transcribe_whisper(path: str, language: str, vad_filter: bool):
    """Whisper 转写；auto 使用自动语言检测。"""
    if whisper is None:
        raise RuntimeError("whisper ASR is disabled")
    await _ensure_whisper()
    return await asyncio.wait_for(
        asyncio.to_thread(whisper.transcribe, path, language, vad_filter),
        timeout=settings.job_timeout_seconds)


async def _download(job: AsrJob, input_url: str) -> str:
    """下载到临时文件，限制大小。"""
    suffix = Path(urlparse(input_url).path).suffix or ".wav"
    if job.cancel_requested:
        job.status = "cancelled"
        return ""
    async with httpx.AsyncClient(timeout=httpx.Timeout(30.0, connect=5.0)) as client:
        async with client.stream("GET", input_url) as response:
            if response.status_code != 200:
                raise RuntimeError("input download failed")
            size = 0
            fd, path = tempfile.mkstemp(prefix="asr-", suffix=suffix)
            try:
                with os.fdopen(fd, "wb") as out:
                    async for chunk in response.aiter_bytes():
                        size += len(chunk)
                        if size > settings.max_input_bytes:
                            raise ValueError("input too large")
                        out.write(chunk)
            except Exception:
                Path(path).unlink(missing_ok=True)
                raise
    return path


if __name__ == "__main__":
    import uvicorn

    configure_logging()
    uvicorn.run("speech_asr_worker.main:app", host="0.0.0.0", port=settings.port,
                log_config=None, access_log=False)
