"""独立 worker 与 worker 客户端测试。"""

from __future__ import annotations

import httpx
from fastapi.testclient import TestClient

from translation_service.manifest import ModelEntry
from translation_service.manager import ModelManager
from translation_service.settings import TranslationSettings
from translation_service.worker import create_worker
from translation_service.worker_client import WorkerClient


class FakeEngine:
    """确定性假引擎。"""

    name = "argos"

    def translate(self, text: str, source: str, target: str, model: str,
                  quality_profile: str | None = None, base_url: str | None = None,
                  glossary: dict[str, str] | None = None) -> str:
        if model == "fail":
            raise RuntimeError("boom")
        return f"[{source}->{target}:{model}] {text}"


class FakeWorker:
    """记录调用的 worker 客户端替身。"""

    called: tuple | None = None

    def translate(self, text: str, source: str, target: str, model: str,
                  engine: str, quality_profile: str | None = None,
                  base_url: str | None = None,
                  glossary: dict[str, str] | None = None) -> str:
        self.called = (text, source, target, model, engine, glossary)
        return "worker-result"


def test_worker_translates_and_reports_errors() -> None:
    client = TestClient(create_worker({"argos": FakeEngine()}))
    ok = client.post("/api/v1/translation-worker/translate", json={
        "text": "hello",
        "source": "en",
        "target": "zh-CN",
        "engine": "argos",
        "model": "fake",
    })
    failed = client.post("/api/v1/translation-worker/translate", json={
        "text": "hello",
        "source": "en",
        "target": "zh-CN",
        "engine": "argos",
        "model": "fail",
    })
    assert ok.status_code == 200
    assert ok.json()["data"]["translatedText"] == "[en->zh-CN:fake] hello"
    assert failed.status_code == 500
    assert failed.json()["data"]["errorCode"] == "WORKER_TRANSLATION_FAILED"


def test_worker_rejects_unsupported_language() -> None:
    client = TestClient(create_worker({"argos": FakeEngine()}))
    response = client.post("/api/v1/translation-worker/translate", json={
        "text": "hello",
        "source": "xx",
        "target": "zh-CN",
        "engine": "argos",
        "model": "fake",
    })
    assert response.status_code == 400
    assert response.json()["data"]["errorCode"] == "UNSUPPORTED_LANG_PAIR"


def test_worker_rejects_llm() -> None:
    client = TestClient(create_worker({"argos": FakeEngine()}))
    response = client.post("/api/v1/translation-worker/translate", json={
        "text": "hello",
        "source": "en",
        "target": "zh-CN",
        "engine": "llm",
        "model": "fake",
    })
    assert response.status_code == 400
    assert response.json()["data"]["errorCode"] == "INVALID_WORKER_ENGINE"


def test_manager_keeps_llm_local_when_worker_configured() -> None:
    class LocalLlm(FakeEngine):
        def translate(self, text, source, target, model, quality_profile=None,
                      base_url=None, glossary=None):
            return "local-llm"

    worker = FakeWorker()
    manager = ModelManager([
        ModelEntry(source="en", target="zh-CN", engine="llm", model="main",
                   license="test", commercial=True, status="enabled"),
    ], TranslationSettings(manifest_path="/nonexistent"), {"llm": LocalLlm()}, worker=worker)
    result = manager.translate("hello", "en", "zh-CN")
    assert result.text == "local-llm"
    assert worker.called is None


def test_worker_client_success_and_error() -> None:
    def ok_handler(request: httpx.Request) -> httpx.Response:
        assert request.url.path == "/api/v1/translation-worker/translate"
        return httpx.Response(200, json={
            "code": 0, "message": "成功",
            "data": {"translatedText": "你好", "engine": "argos"},
        })

    def error_handler(request: httpx.Request) -> httpx.Response:
        return httpx.Response(503, json={
            "code": 50000, "message": "worker unavailable",
            "data": {"errorCode": "WORKER_UNAVAILABLE"},
        })

    client = WorkerClient("http://worker", transport=httpx.MockTransport(ok_handler))
    assert client.translate("hello", "en", "zh-CN", "fake", "argos") == "你好"
    bad = WorkerClient("http://worker", transport=httpx.MockTransport(error_handler))
    try:
        bad.translate("hello", "en", "zh-CN", "fake", "argos")
    except Exception as exc:
        assert getattr(exc, "code") == "WORKER_UNAVAILABLE"
    else:
        raise AssertionError("worker error should be raised")


def test_manager_delegates_to_worker() -> None:
    worker = FakeWorker()
    manager = ModelManager([
        ModelEntry(source="en", target="zh-CN", engine="argos", model="fake",
                   license="test", commercial=True, status="enabled"),
    ], TranslationSettings(manifest_path="/nonexistent"), worker=worker)
    result = manager.translate("hello", "en", "zh-CN")
    assert result.text == "worker-result"
    assert worker.called is not None
    assert worker.called[:5] == ("hello", "en", "zh-CN", "fake", "argos")


def test_cpu_fallback_skips_llm_entries() -> None:
    class LlmEngine(FakeEngine):
        name = "llm"

        def translate(self, text, source, target, model, quality_profile=None,
                      base_url=None, glossary=None):
            return "llm-result"

    class CpuEngine(FakeEngine):
        name = "argos"

        def translate(self, text, source, target, model, quality_profile=None,
                      base_url=None, glossary=None):
            return "cpu-result"

    manager = ModelManager([
        ModelEntry(source="en", target="zh-CN", engine="llm", model="main",
                   license="test", commercial=True, status="enabled"),
        ModelEntry(source="en", target="zh-CN", engine="argos", model="cpu",
                   license="test", commercial=True, status="enabled", mode="fast"),
    ], TranslationSettings(manifest_path="/nonexistent"),
        {"llm": LlmEngine(), "argos": CpuEngine()})
    result = manager.translate_cpu("hello", "en", "zh-CN")
    assert result.text == "cpu-result"
    assert result.engine == "argos"
