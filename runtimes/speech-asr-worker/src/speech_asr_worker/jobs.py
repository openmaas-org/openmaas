"""进程内 ASR 任务状态。"""

from __future__ import annotations

import threading
import time
from dataclasses import dataclass, field


@dataclass
class AsrJob:
    """worker 内部任务。"""

    job_id: str
    language: str = "zh-CN"
    request_id: str | None = None
    trace_id: str | None = None
    status: str = "queued"
    transcript: str | None = None
    detected_language: str | None = None
    detected_language_probability: float | None = None
    audio_seconds: float | None = None
    error_code: str | None = None
    error_message: str | None = None
    cancel_requested: bool = False
    created_monotonic: float = field(default_factory=time.monotonic)
    finished_monotonic: float | None = None
    lock: threading.Lock = field(default_factory=threading.Lock, repr=False)

    def snapshot(self) -> dict:
        """返回可 JSON 序列化快照。"""
        return {
            "jobId": self.job_id,
            "status": self.status,
            "transcript": self.transcript,
            "detectedLanguage": self.detected_language,
            "detectedLanguageProbability": self.detected_language_probability,
            "audioSeconds": self.audio_seconds,
            "errorCode": self.error_code,
            "errorMessage": self.error_message,
        }


class JobStore:
    """线程安全的任务表；终态任务按 TTL 清理，避免长期运行内存增长。"""

    def __init__(self, ttl_seconds: int = 900, max_jobs: int = 1000) -> None:
        self._jobs: dict[str, AsrJob] = {}
        self._lock = threading.Lock()
        self._ttl = max(60, ttl_seconds)
        self._max_jobs = max(10, max_jobs)

    def _prune(self) -> None:
        now = time.monotonic()
        expired = [key for key, job in self._jobs.items()
                   if job.finished_monotonic is not None
                   and now - job.finished_monotonic > self._ttl]
        for key in expired:
            self._jobs.pop(key, None)
        if len(self._jobs) <= self._max_jobs:
            return
        terminal = sorted(
            ((key, job) for key, job in self._jobs.items()
             if job.finished_monotonic is not None),
            key=lambda item: item[1].finished_monotonic or 0)
        for key, _ in terminal[:len(self._jobs) - self._max_jobs]:
            self._jobs.pop(key, None)

    def create(self, job_id: str, language: str = "zh-CN",
               request_id: str | None = None, trace_id: str | None = None) -> AsrJob:
        with self._lock:
            self._prune()
            job = self._jobs.get(job_id)
            if job is None:
                job = AsrJob(job_id=job_id, language=language,
                             request_id=request_id, trace_id=trace_id)
                self._jobs[job_id] = job
            return job

    def get(self, job_id: str) -> AsrJob | None:
        with self._lock:
            self._prune()
            return self._jobs.get(job_id)

    def cancel(self, job_id: str) -> AsrJob | None:
        with self._lock:
            job = self._jobs.get(job_id)
            if job is None:
                return None
            if job.status == "queued":
                job.status = "cancelled"
                job.finished_monotonic = time.monotonic()
            elif job.status == "running":
                job.cancel_requested = True
            return job

    def finish(self, job: AsrJob) -> None:
        """记录终态时间。"""
        with self._lock:
            job.finished_monotonic = time.monotonic()
