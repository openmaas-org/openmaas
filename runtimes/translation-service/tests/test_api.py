"""翻译服务 API 单测（使用假引擎，不加载模型）。"""

from __future__ import annotations

import json

from fastapi.testclient import TestClient

from translation_service.detect import detect_language
from translation_service.feedback import FeedbackStore
from translation_service.languages import LANGUAGES
from translation_service.main import create_app
from translation_service.manifest import ModelEntry
from translation_service.manager import ModelManager
from translation_service.settings import TranslationSettings


class FakeEngine:
    """确定性假引擎；fail-* 模型模拟引擎失败。"""

    name = "argos"

    def translate(self, text: str, source: str, target: str, model: str,
                  quality_profile: str | None = None, base_url: str | None = None,
                  glossary: dict[str, str] | None = None) -> str:
        if model.startswith("fail-"):
            raise RuntimeError("simulated engine failure")
        return f"[{source}->{target}:{model}] {text}"


def make_client(max_chars: int = 5000,
                feedback_store: FeedbackStore | None = None,
                glossary_path: str = "/nonexistent") -> TestClient:
    """构建测试客户端。"""
    entries = [
        ModelEntry(source="en", target="zh-CN", engine="argos", model="fake-standard",
                   license="test", commercial=True, status="enabled"),
        ModelEntry(source="en", target="zh-CN", engine="argos", model="fake-fast",
                   license="test", commercial=True, status="enabled", mode="fast"),
        ModelEntry(source="en", target="zh-CN", engine="argos", model="fail-high",
                   license="test", commercial=True, status="enabled", mode="high"),
        ModelEntry(source="zh-CN", target="en", engine="argos", model="fake-standard",
                   license="test", commercial=True, status="enabled"),
        ModelEntry(source="en", target="fr", engine="argos", model="fake-standard",
                   license="test", commercial=True, status="degraded"),
        ModelEntry(source="fr", target="en", engine="argos", model="fake-standard",
                   license="test", commercial=True, status="enabled"),
    ]
    settings = TranslationSettings(
        manifest_path="/nonexistent", max_chars=max_chars,
        hot_pairs="en->zh-CN,zh-CN->en", glossary_path=glossary_path)
    manager = ModelManager(entries, settings, {"argos": FakeEngine()})
    return TestClient(create_app(manager, feedback_store))


def test_translate_returns_result() -> None:
    with make_client() as client:
        response = client.post("/api/v1/translation/translate", json={
            "text": "Hello world.",
            "sourceLang": "en",
            "targetLang": "zh",
        })
    assert response.status_code == 200
    body = response.json()
    assert body["code"] == 0
    assert body["data"]["sourceLang"] == "en"
    assert body["data"]["targetLang"] == "zh-CN"
    assert body["data"]["translatedText"] == "[en->zh-CN:fake-standard] Hello world."
    assert body["data"]["qualityStatus"] == "enabled"
    assert body["data"]["modeRequested"] == "auto"
    assert body["data"]["modeEffective"] == "standard"
    assert body["data"]["fallbackUsed"] is False
    assert body["data"]["route"] == "direct"
    assert body["data"]["via"] is None


def test_degraded_status_is_returned() -> None:
    with make_client() as client:
        response = client.post("/api/v1/translation/translate", json={
            "text": "Hello",
            "sourceLang": "en",
            "targetLang": "fr",
        })
    assert response.status_code == 200
    assert response.json()["data"]["qualityStatus"] == "degraded"


def test_pivot_route_and_disable() -> None:
    with make_client() as client:
        pivot = client.post("/api/v1/translation/translate", json={
            "text": "Bonjour",
            "sourceLang": "fr",
            "targetLang": "zh-CN",
        })
        disabled = client.post("/api/v1/translation/translate", json={
            "text": "Bonjour",
            "sourceLang": "fr",
            "targetLang": "zh-CN",
            "allowPivot": False,
        })
    assert pivot.status_code == 200
    data = pivot.json()["data"]
    assert data["route"] == "pivot"
    assert data["via"] == "en"
    assert data["engine"].startswith("pivot:")
    assert data["fallbackUsed"] is False
    assert disabled.status_code == 400
    assert disabled.json()["data"]["errorCode"] == "UNSUPPORTED_LANG_PAIR"


def test_languages_include_pivot_targets() -> None:
    with make_client() as client:
        languages = client.get("/api/v1/translation/languages").json()["data"]["languages"]
    source = next(item for item in languages if item["code"] == "fr")
    target = next(item for item in source["targets"] if item["target"] == "zh-CN")
    assert target["route"] == "pivot"
    assert target["via"] == "en"
    assert target["modes"]["auto"]["engine"].startswith("pivot:")


def test_unsupported_pair() -> None:
    with make_client() as client:
        response = client.post("/api/v1/translation/translate", json={
            "text": "Hello",
            "sourceLang": "fr",
            "targetLang": "ja",
        })
    assert response.status_code == 400
    assert response.json()["data"]["errorCode"] == "UNSUPPORTED_LANG_PAIR"


def test_text_too_long() -> None:
    with make_client(max_chars=5) as client:
        response = client.post("/api/v1/translation/translate", json={
            "text": "123456",
            "sourceLang": "en",
            "targetLang": "zh-CN",
        })
    assert response.status_code == 413
    assert response.json()["data"]["errorCode"] == "TEXT_TOO_LONG"


def test_languages_and_health() -> None:
    with make_client() as client:
        languages = client.get("/api/v1/translation/languages")
        ready = client.get("/healthz/ready")
        live = client.get("/healthz/live")
    assert languages.status_code == 200
    assert "zh-CN" in [item["code"] for item in languages.json()["data"]["languages"]]
    assert ready.status_code == 200
    assert live.json()["status"] == "ok"


def test_mode_selection_and_languages() -> None:
    with make_client() as client:
        fast = client.post("/api/v1/translation/translate", json={
            "text": "Hello",
            "sourceLang": "en",
            "targetLang": "zh",
            "mode": "fast",
        })
        languages = client.get("/api/v1/translation/languages").json()["data"]["languages"]
    assert fast.status_code == 200
    assert fast.json()["data"]["modeEffective"] == "fast"
    source = next(item for item in languages if item["code"] == "en")
    target = next(item for item in source["targets"] if item["target"] == "zh-CN")
    assert set(target["modes"]) == {"fast", "standard", "high"}


def test_mode_unavailable_without_fallback() -> None:
    with make_client() as client:
        response = client.post("/api/v1/translation/translate", json={
            "text": "Hello",
            "sourceLang": "en",
            "targetLang": "fr",
            "mode": "fast",
        })
    assert response.status_code == 400
    assert response.json()["data"]["errorCode"] == "MODE_UNAVAILABLE"


def test_explicit_fallback_marks_effective_mode() -> None:
    with make_client() as client:
        response = client.post("/api/v1/translation/translate", json={
            "text": "Hello",
            "sourceLang": "en",
            "targetLang": "zh-CN",
            "mode": "high",
            "allowFallback": True,
        })
    assert response.status_code == 200
    data = response.json()["data"]
    assert data["modeRequested"] == "high"
    assert data["modeEffective"] == "standard"
    assert data["fallbackUsed"] is True


def test_layout_preserves_newlines() -> None:
    with make_client() as client:
        response = client.post("/api/v1/translation/translate", json={
            "text": "Hello.\n\n- Item one.\n- Item two.",
            "sourceLang": "en",
            "targetLang": "zh-CN",
        })
    assert response.status_code == 200
    translated = response.json()["data"]["translatedText"]
    assert "\n\n" in translated
    assert "\n" in translated
    assert "- Item one." in translated
    assert "- Item two." in translated


def test_english_matrix_is_complete() -> None:
    entries = []
    for code in LANGUAGES:
        if code == "en":
            continue
        entries.append(ModelEntry(source="en", target=code, engine="argos", model="fake",
                                  license="test", commercial=True, status="enabled"))
        entries.append(ModelEntry(source=code, target="en", engine="argos", model="fake",
                                  license="test", commercial=True, status="enabled"))
    manager = ModelManager(entries, TranslationSettings(manifest_path="/nonexistent"))
    languages = manager.languages()
    assert len(languages) == len(LANGUAGES)
    assert sum(len(item["targets"]) for item in languages) == len(LANGUAGES) * (len(LANGUAGES) - 1)
    assert all(
        target["route"] == "direct"
        for item in languages
        for target in item["targets"]
        if "en" in (item["code"], target["target"])
    )


def test_detect_script_languages() -> None:
    samples = {
        "你好，我是安娜。": "zh-CN",
        "こんにちは、ユミです。": "ja",
        "안녕하세요, 미나입니다.": "ko",
        "Здравствуйте, я Попова.": "ru",
        "مرحبا، أنا حسن.": "ar",
    }
    for text, expected in samples.items():
        result = detect_language(text)
        assert result.language == expected
        assert result.reliable is True


def test_detect_latin_languages() -> None:
    samples = {
        "Hello, how are you?": "en",
        "Bonjour, je m'appelle Sophie.": "fr",
        "Hola, me llamo Luna.": "es",
        "Olá, eu sou o Kaka.": "pt-BR",
        "Guten Tag, ich bin Hans.": "de",
    }
    for text, expected in samples.items():
        result = detect_language(text)
        assert result.language == expected
        assert result.reliable is True


def test_detect_new_pilot_languages() -> None:
    samples = {
        "Ciao, come stai?": "it",
        "Goedemorgen, hoe gaat het?": "nl",
        "Dzień dobry, jak się masz?": "pl",
        "Merhaba, nasılsın?": "tr",
        "Xin chào, bạn khỏe không?": "vi",
        "سلام، حال شما چطور است؟": "fa",
        "مرحبا، كيف حالك؟": "ar",
    }
    for text, expected in samples.items():
        result = detect_language(text)
        assert result.language == expected
        assert result.reliable is True


def test_detect_batch2a_languages() -> None:
    samples = {
        "Saya ingin memesan tiket kereta.": "id",
        "Saya ingin menempah tiket keretapi.": "ms",
        "Dobrý den, děkuji.": "cs",
        "Jag vill boka en biljett.": "sv",
        "Jeg vil bestille en billet.": "da",
        "Jeg vil bestille en billett.": "nb",
    }
    for text, expected in samples.items():
        result = detect_language(text)
        assert result.language == expected
        assert result.reliable is True


def test_detect_batch2b_languages() -> None:
    samples = {
        "Привіт, я турист.": "uk",
        "Здравейте, аз съм турист.": "bg",
        "नमस्ते, मैं एक पर्यटक हूँ।": "hi",
        "שלום, אני תייר.": "he",
        "สวัสดี ฉันเป็นนักท่องเที่ยว": "th",
        "Γεια σας, είμαι τουρίστας.": "el",
        "Здравствуйте, я турист.": "ru",
    }
    for text, expected in samples.items():
        result = detect_language(text)
        assert result.language == expected
        assert result.reliable is True


def test_detect_low_confidence_does_not_switch() -> None:
    result = detect_language("no")
    assert result.reliable is False
    assert result.language is None
    assert detect_language("").method == "empty"


def test_detect_api() -> None:
    with make_client() as client:
        response = client.post("/api/v1/translation/detect", json={
            "text": "こんにちは。",
        })
    assert response.status_code == 200
    data = response.json()["data"]
    assert data["language"] == "ja"
    assert data["reliable"] is True


def test_feedback_records_metadata_only(tmp_path) -> None:
    path = tmp_path / "feedback.jsonl"
    store = FeedbackStore(path)
    with make_client(feedback_store=store) as client:
        response = client.post("/api/v1/translation/feedback", json={
            "requestId": "req-1",
            "sourceLang": "zh",
            "targetLang": "en",
            "route": "pivot",
            "via": "en",
            "modeRequested": "auto",
            "modeEffective": "standard",
            "engine": "pivot:argos+argos",
            "qualityStatus": "degraded",
            "fallbackUsed": False,
            "issue": "terminology",
            "note": "专名不一致",
        })
    assert response.status_code == 200
    data = response.json()["data"]
    assert data["feedbackId"]
    record = json.loads(path.read_text(encoding="utf-8"))
    assert record["sourceLang"] == "zh-CN"
    assert record["targetLang"] == "en"
    assert record["issue"] == "terminology"
    assert record["note"] == "专名不一致"
    assert "text" not in record
    assert "translatedText" not in record


def test_feedback_rejects_unsupported_language(tmp_path) -> None:
    with make_client(feedback_store=FeedbackStore(tmp_path / "feedback.jsonl")) as client:
        response = client.post("/api/v1/translation/feedback", json={
            "sourceLang": "xx",
            "targetLang": "en",
            "engine": "argos",
            "issue": "other",
        })
    assert response.status_code == 400
    assert response.json()["data"]["errorCode"] == "UNSUPPORTED_LANG_PAIR"


def test_glossaries_api_and_translate(tmp_path) -> None:
    path = tmp_path / "glossary.json"
    path.write_text(json.dumps({
        "default": "general",
        "profiles": {
            "general": {"name": "通用", "pairs": {"en->zh-CN": {"hello": "你好"}}},
            "business": {"name": "商务", "pairs": {"en->zh-CN": {"MOQ": "最小起订量"}}},
        },
    }), encoding="utf-8")
    with make_client(glossary_path=str(path)) as client:
        glossaries = client.get("/api/v1/translation/glossaries").json()["data"]
        response = client.post("/api/v1/translation/translate", json={
            "text": "MOQ",
            "sourceLang": "en",
            "targetLang": "zh-CN",
            "glossary": "business",
        })
    assert glossaries["default"] == "general"
    assert [item["id"] for item in glossaries["glossaries"]] == ["general", "business"]
    assert response.status_code == 200
    assert response.json()["data"]["glossary"] == "business"
