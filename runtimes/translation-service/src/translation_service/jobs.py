"""翻译异步任务：统一 job 状态、后台执行与短期结果存储。"""

from __future__ import annotations

import json
import logging
import threading
import time
import uuid
from dataclasses import dataclass
from datetime import datetime, timezone
from typing import Any

from translation_service.manager import ModelManager, TranslationAttempt, TranslationResult
from translation_service.errors import TranslationError

logger = logging.getLogger(__name__)

JOB_QUEUED = "QUEUED"
JOB_WAITING_GPU = "WAITING_GPU"
JOB_RUNNING = "RUNNING"
JOB_FALLBACK = "FALLBACK"
JOB_SUCCEEDED = "SUCCEEDED"
JOB_FAILED = "FAILED"
JOB_CANCELLED = "CANCELLED"
TERMINAL = {JOB_SUCCEEDED, JOB_FAILED, JOB_CANCELLED}


def _now() -> str:
    return datetime.now(timezone.utc).isoformat()


def _json(value: Any) -> str:
    return json.dumps(value, ensure_ascii=False)


def _result_payload(result: TranslationResult, request_id: str, glossary: str | None,
                    char_count: int = 0, elapsed_ms: float = 0.0,
                    fallback_reason: str | None = None) -> dict:
    return {
        "requestId": request_id,
        "translatedText": result.text,
        "sourceLang": result.source,
        "targetLang": result.target,
        "engine": result.engine,
        "qualityStatus": result.quality_status,
        "modeRequested": result.mode_requested,
        "modeEffective": result.mode_effective,
        "glossary": glossary or "",
        "route": result.route,
        "via": result.via,
        "fallbackUsed": result.fallback_used,
        "charCount": int(char_count),
        "processingTimeMs": round(float(elapsed_ms), 1),
        "fallbackReason": fallback_reason,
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
    }


class JobStore:
    """Job 存储抽象；Redis 用于生产，内存实现用于测试/Redis 不可用降级。"""

    def create(self, job: dict, idempotency_key: str) -> str:
        raise NotImplementedError

    def get(self, job_id: str) -> dict | None:
        raise NotImplementedError

    def get_by_idempotency(self, key: str) -> dict | None:
        raise NotImplementedError

    def update(self, job_id: str, **fields: Any) -> dict:
        raise NotImplementedError


class MemoryJobStore(JobStore):
    """进程内 job store；仅用于测试或 Redis 不可用的降级。"""

    def __init__(self, ttl_seconds: int = 86400) -> None:
        self._jobs: dict[str, dict] = {}
        self._idem: dict[str, str] = {}
        self._lock = threading.Lock()
        self._ttl = ttl_seconds

    def create(self, job: dict, idempotency_key: str) -> str:
        with self._lock:
            self._jobs[job["jobId"]] = job
            if idempotency_key:
                self._idem[idempotency_key] = job["jobId"]
            return job["jobId"]

    def get(self, job_id: str) -> dict | None:
        with self._lock:
            job = self._jobs.get(job_id)
            return dict(job) if job else None

    def get_by_idempotency(self, key: str) -> dict | None:
        with self._lock:
            job_id = self._idem.get(key)
            return dict(self._jobs[job_id]) if job_id else None

    def update(self, job_id: str, **fields: Any) -> dict:
        with self._lock:
            job = self._jobs.get(job_id)
            if job is None:
                raise KeyError(job_id)
            job.update(fields)
            return dict(job)


class RedisJobStore(JobStore):
    """Redis job store；job 与 idempotency 键均带 TTL。"""

    PREFIX = "maas:translation:job:"
    IDEM = "maas:translation:idem:"

    def __init__(self, url: str, ttl_seconds: int = 86400) -> None:
        import redis  # noqa: PLC0415

        self._client = redis.Redis.from_url(url, decode_responses=True)
        self._client.ping()
        self._ttl = max(60, int(ttl_seconds))

    def create(self, job: dict, idempotency_key: str) -> str:
        job_id = job["jobId"]
        self._client.setex(self.PREFIX + job_id, self._ttl, _json(job))
        if idempotency_key:
            self._client.setex(self.IDEM + idempotency_key, self._ttl, job_id)
        return job_id

    def get(self, job_id: str) -> dict | None:
        raw = self._client.get(self.PREFIX + job_id)
        return json.loads(raw) if raw else None

    def get_by_idempotency(self, key: str) -> dict | None:
        job_id = self._client.get(self.IDEM + key)
        return self.get(job_id) if job_id else None

    def update(self, job_id: str, **fields: Any) -> dict:
        job = self.get(job_id)
        if job is None:
            raise KeyError(job_id)
        job.update(fields)
        self._client.setex(self.PREFIX + job_id, self._ttl, _json(job))
        return job


def public_job(job: dict | None) -> dict | None:
    """返回给前端的 job 视图；不返回原文。"""
    if job is None:
        return None
    return {
        "jobId": job.get("jobId"),
        "status": job.get("status"),
        "createdAt": job.get("createdAt"),
        "startedAt": job.get("startedAt"),
        "finishedAt": job.get("finishedAt"),
        "progress": job.get("progress", 0),
        "result": job.get("result"),
        "error": job.get("error"),
    }


class JobRunner:
    """后台执行翻译 job；不占用 HTTP 请求线程。"""

    def __init__(self, manager: ModelManager, store: JobStore, semaphore,
                 queue_timeout_seconds: float = 60.0,
                 gpu_deadline_seconds: float = 30.0,
                 cpu_fallback_enabled: bool = True) -> None:
        self._manager = manager
        self._store = store
        self._semaphore = semaphore
        self._queue_timeout = max(1.0, float(queue_timeout_seconds))
        self._gpu_deadline = max(0.1, float(gpu_deadline_seconds))
        self._cpu_fallback = bool(cpu_fallback_enabled)

    def submit(self, payload: dict, idempotency_key: str = "") -> dict:
        key = (idempotency_key or "").strip()
        if key:
            existing = self._store.get_by_idempotency(key)
            if existing:
                return existing
        job_id = uuid.uuid4().hex
        job = {
            "jobId": job_id,
            "status": JOB_QUEUED,
            "createdAt": _now(),
            "startedAt": None,
            "finishedAt": None,
            "progress": 0,
            "payload": payload,
            "result": None,
            "error": None,
            "cancelRequested": False,
        }
        self._store.create(job, key)
        threading.Thread(target=self._run, args=(job_id,), daemon=True,
                         name=f"translation-job-{job_id[:8]}").start()
        return job

    def _translate_job(self, job_id: str, payload: dict,
                       request_id: str) -> tuple[TranslationResult, str | None]:
        """严格 GPU 等待：30 秒未完成 LLM 调用则切到 fast CPU fallback。"""
        requested_mode = str(payload.get("mode") or "auto")
        if not self._cpu_fallback or requested_mode == "fast":
            return self._invoke(payload, request_id, requested_mode,
                                bool(payload.get("allowFallback", False))), None
        state: dict[str, Any] = {}
        done = threading.Event()

        def invoke() -> None:
            try:
                state["result"] = self._invoke(
                    payload, request_id, requested_mode,
                    bool(payload.get("allowFallback", False)))
            except BaseException as exc:  # noqa: BLE001 - 交给 job 线程处理
                state["error"] = exc
            finally:
                done.set()

        thread = threading.Thread(target=invoke, daemon=True,
                                  name=f"translation-gpu-wait-{job_id[:8]}")
        thread.start()
        if done.wait(self._gpu_deadline):
            if "error" in state:
                raise state["error"]
            return state["result"], None
        logger.warning(
            "event=translation.job fallback=gpu_timeout jobId=%s deadlineS=%s",
            job_id, self._gpu_deadline)
        return self._cpu_fallback_result(payload, request_id), "GPU_TOKEN_TIMEOUT"

    def _invoke(self, payload: dict, request_id: str, mode: str,
                allow_fallback: bool) -> TranslationResult:
        """按 job payload 调用模型管理器。"""
        return self._manager.translate(
            payload["text"], payload["sourceLang"], payload["targetLang"],
            mode=mode, allow_fallback=allow_fallback,
            request_id=request_id,
            allow_pivot=bool(payload.get("allowPivot", True)),
            glossary=payload.get("glossary"))

    def _cpu_fallback_result(self, payload: dict,
                             request_id: str) -> TranslationResult:
        """LLM/GPU 超时后使用 fast CPU 引擎，并保留原请求模式语义。"""
        try:
            cpu = self._manager.translate_cpu(
                payload["text"], payload["sourceLang"], payload["targetLang"],
                request_id=f"{request_id}:cpu",
                allow_pivot=bool(payload.get("allowPivot", True)),
                glossary=payload.get("glossary"))
        except TranslationError as exc:
            raise TranslationError(
                "GPU_FALLBACK_FAILED",
                f"GPU 等待超时且 CPU fallback 失败：{exc.message}",
                503,
            ) from exc
        requested_mode = str(payload.get("mode") or "auto")
        timeout = TranslationAttempt(
            "gpu-wait", "direct", 1, "timeout", "GPU_TOKEN_TIMEOUT",
            int(self._gpu_deadline * 1000))
        return TranslationResult(
            cpu.text, cpu.source, cpu.target, cpu.engine, cpu.quality_status,
            requested_mode, cpu.mode_effective, True,
            (timeout, *cpu.attempts), route=cpu.route, via=cpu.via)

    def _run(self, job_id: str) -> None:
        job = self._store.get(job_id)
        if job is None:
            return
        if job.get("cancelRequested"):
            self._store.update(job_id, status=JOB_CANCELLED, finishedAt=_now())
            return
        acquired = False
        try:
            self._store.update(job_id, status=JOB_WAITING_GPU)
            acquired = self._semaphore.acquire(timeout=self._queue_timeout)
            if not acquired:
                raise TranslationError("TRANSLATION_QUEUE_TIMEOUT", "翻译任务排队超时", 503)
            latest = self._store.get(job_id) or job
            if latest.get("cancelRequested"):
                self._store.update(job_id, status=JOB_CANCELLED, finishedAt=_now())
                return
            payload = latest["payload"]
            request_id = uuid.uuid4().hex
            self._store.update(job_id, status=JOB_RUNNING, startedAt=_now(),
                               progress=10)
            started = time.perf_counter()
            result, fallback_reason = self._translate_job(job_id, payload, request_id)
            if self._store.get(job_id).get("cancelRequested"):
                self._store.update(job_id, status=JOB_CANCELLED, finishedAt=_now(),
                                   progress=100)
                return
            self._store.update(
                job_id, status=JOB_SUCCEEDED, finishedAt=_now(), progress=100,
                result=_result_payload(
                    result, request_id, payload.get("glossary"),
                    len(payload["text"]),
                    (time.perf_counter() - started) * 1000,
                    fallback_reason),
                error=None)
            logger.info("event=translation.job status=ok jobId=%s requestId=%s fallback=%s",
                        job_id, request_id, fallback_reason or "-")
        except TranslationError as exc:
            self._store.update(
                job_id, status=JOB_FAILED, finishedAt=_now(), progress=100,
                error={"code": exc.code, "message": exc.message,
                       "status": exc.status_code})
            logger.warning("event=translation.job status=error jobId=%s code=%s",
                           job_id, exc.code)
        except Exception as exc:  # noqa: BLE001 - 后台任务必须落终态
            self._store.update(
                job_id, status=JOB_FAILED, finishedAt=_now(), progress=100,
                error={"code": "INTERNAL_ERROR", "message": str(exc), "status": 500})
            logger.exception("event=translation.job status=error jobId=%s", job_id)
        finally:
            if acquired:
                self._semaphore.release()

    def get(self, job_id: str) -> dict | None:
        return self._store.get(job_id)

    def cancel(self, job_id: str) -> dict | None:
        job = self._store.get(job_id)
        if job is None:
            return None
        if job.get("status") in TERMINAL:
            return job
        if job.get("status") == JOB_QUEUED:
            return self._store.update(job_id, status=JOB_CANCELLED,
                                      finishedAt=_now(), cancelRequested=True)
        return self._store.update(job_id, cancelRequested=True)
