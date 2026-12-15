"""异步翻译 job：严格 GPU deadline 与 CPU fallback。"""

from __future__ import annotations

import threading
import time

from translation_service.jobs import (
    JOB_FAILED, JOB_SUCCEEDED, JobRunner, MemoryJobStore,
)
from translation_service.manager import TranslationAttempt, TranslationResult


class FakeManager:
    """标准模式慢、fast 模式快的模型管理器替身。"""

    def __init__(self, slow_seconds: float = 0.2, fast_fails: bool = False) -> None:
        self.slow_seconds = slow_seconds
        self.fast_fails = fast_fails

    def translate(self, text: str, source: str, target: str, mode: str = "auto",
                  allow_fallback: bool = False, request_id: str | None = None,
                  allow_pivot: bool = True,
                  glossary: str | None = None) -> TranslationResult:
        if mode != "fast":
            time.sleep(self.slow_seconds)
        if mode == "fast" and self.fast_fails:
            from translation_service.errors import TranslationError
            raise TranslationError("ARGOS_UNAVAILABLE", "argos unavailable", 503)
        engine = "argos" if mode == "fast" else "llm"
        return TranslationResult(
            f"{mode}:{text}", source, target, engine,
            "degraded", mode, mode, False,
            (TranslationAttempt(engine, "direct", 1, "ok", None, 1),),
        )

    def translate_cpu(self, text: str, source: str, target: str,
                      request_id: str | None = None,
                      allow_pivot: bool = True,
                      glossary: str | None = None) -> TranslationResult:
        return self.translate(text, source, target, mode="fast",
                              request_id=request_id, allow_pivot=allow_pivot,
                              glossary=glossary)


def _wait_terminal(store: MemoryJobStore, job_id: str) -> dict:
    deadline = time.monotonic() + 2
    while time.monotonic() < deadline:
        job = store.get(job_id)
        if job and job["status"] in (JOB_SUCCEEDED, JOB_FAILED):
            return job
        time.sleep(0.01)
    raise AssertionError("job did not finish")


def _runner(manager) -> tuple[JobRunner, MemoryJobStore]:
    store = MemoryJobStore()
    return JobRunner(manager, store, threading.BoundedSemaphore(1),
                     gpu_deadline_seconds=0.05), store


def test_gpu_deadline_falls_back_to_fast_cpu() -> None:
    runner, store = _runner(FakeManager())
    job = runner.submit({
        "text": "hello", "sourceLang": "en", "targetLang": "zh-CN",
        "mode": "standard", "allowFallback": True,
    })
    result = _wait_terminal(store, job["jobId"])
    assert result["status"] == JOB_SUCCEEDED
    assert result["result"]["translatedText"] == "fast:hello"
    assert result["result"]["fallbackUsed"] is True
    assert result["result"]["fallbackReason"] == "GPU_TOKEN_TIMEOUT"
    assert result["result"]["fallbackChain"][0]["errorCode"] == "GPU_TOKEN_TIMEOUT"


def test_fast_result_is_not_marked_as_fallback() -> None:
    runner, store = _runner(FakeManager(slow_seconds=0))
    job = runner.submit({
        "text": "hello", "sourceLang": "en", "targetLang": "zh-CN",
        "mode": "standard", "allowFallback": True,
    })
    result = _wait_terminal(store, job["jobId"])
    assert result["status"] == JOB_SUCCEEDED
    assert result["result"]["translatedText"] == "standard:hello"
    assert result["result"]["fallbackUsed"] is False
    assert result["result"]["fallbackReason"] is None


def test_cpu_fallback_failure_marks_job_failed() -> None:
    runner, store = _runner(FakeManager(fast_fails=True))
    job = runner.submit({
        "text": "hello", "sourceLang": "en", "targetLang": "zh-CN",
        "mode": "standard", "allowFallback": True,
    })
    result = _wait_terminal(store, job["jobId"])
    assert result["status"] == JOB_FAILED
    assert result["error"]["code"] == "GPU_FALLBACK_FAILED"
