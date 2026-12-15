"""许可证门禁与术语表加载测试。"""

from __future__ import annotations

import json
from pathlib import Path

from translation_service.glossary import load_glossary, load_glossary_profiles
from translation_service.errors import TranslationError
from translation_service.manifest import ModelEntry
from translation_service.manager import ModelManager
from translation_service.settings import TranslationSettings


def test_commercial_gate_filters_noncommercial_entries() -> None:
    entries = [
        ModelEntry(source="en", target="zh-CN", engine="argos", model="ok",
                   license="Apache-2.0", commercial=True, status="enabled"),
        ModelEntry(source="en", target="zh-CN", engine="llm", model="restricted",
                   license="OpenRAIL-M", commercial=False, status="enabled"),
    ]
    manager = ModelManager(entries, TranslationSettings(require_commercial=True))
    languages = manager.languages()
    assert languages[0]["targets"][0]["modes"]["standard"]["engine"] == "argos"


def test_degraded_gate_can_disable_degraded_entries() -> None:
    entries = [
        ModelEntry(source="en", target="fr", engine="argos", model="ok",
                   license="test", commercial=True, status="degraded"),
    ]
    manager = ModelManager(entries, TranslationSettings(allow_degraded=False))
    assert manager.languages() == []


def test_glossary_loader_missing_file(tmp_path: Path) -> None:
    assert load_glossary(tmp_path / "missing.json") == {}


def test_glossary_loader_parses_pairs(tmp_path: Path) -> None:
    path = tmp_path / "glossary.json"
    path.write_text('{"en->zh-CN": {"Jianshe Road": "建设路"}}', encoding="utf-8")
    assert load_glossary(path)[("en", "zh-CN")] == {"Jianshe Road": "建设路"}


class RecordingEngine:
    """记录传入术语表的假引擎。"""

    name = "argos"
    last_glossary: dict[str, str] | None = None

    def translate(self, text: str, source: str, target: str, model: str,
                  quality_profile: str | None = None, base_url: str | None = None,
                  glossary: dict[str, str] | None = None) -> str:
        self.last_glossary = glossary
        return f"[{source}->{target}] {text}"


def test_glossary_profiles_and_selection(tmp_path: Path) -> None:
    path = tmp_path / "glossary.json"
    path.write_text(json.dumps({
        "default": "business",
        "profiles": {
            "general": {"name": "通用", "pairs": {"en->zh-CN": {"hello": "你好"}}},
            "business": {"name": "商务", "pairs": {"en->zh-CN": {"MOQ": "最小起订量"}}},
        },
    }), encoding="utf-8")
    profiles, default = load_glossary_profiles(path)
    assert default == "business"
    assert set(profiles) == {"general", "business"}
    assert profiles["business"].name == "商务"
    assert profiles["business"].term_count == 1

    engine = RecordingEngine()
    manager = ModelManager([
        ModelEntry(source="en", target="zh-CN", engine="argos", model="fake",
                   license="test", commercial=True, status="enabled"),
    ], TranslationSettings(manifest_path="/nonexistent", glossary_path=str(path)),
        {"argos": engine})
    manager.translate("MOQ", "en", "zh-CN", glossary="business")
    assert engine.last_glossary == {"MOQ": "最小起订量"}
    assert manager.glossaries()[1]["name"] == "商务"
    try:
        manager.translate("hello", "en", "zh-CN", glossary="missing")
    except TranslationError as exc:
        assert exc.code == "INVALID_GLOSSARY"
    else:
        raise AssertionError("missing glossary should be rejected")
