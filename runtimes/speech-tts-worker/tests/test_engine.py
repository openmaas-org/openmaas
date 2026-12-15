"""TTS worker 单元测试（不加载模型）。"""

from speech_tts_worker.engine import KokoroEngine, _split_text
from speech_tts_worker.jobs import JobStore
from speech_tts_worker.main import _idle_interval
from speech_tts_worker.settings import TtsSettings


def test_split_text_keeps_words():
    parts = _split_text("人工智能模型服务平台面向金融和法律行业提供模型微调、推理服务和语音能力。", 20)
    assert parts
    assert all(len(p) <= 24 for p in parts)
    assert "".join(parts).startswith("人工智能模型服务平台")


def test_cancel_queued():
    store = JobStore()
    store.create("t1")
    store.cancel("t1")
    assert store.get("t1").status == "cancelled"


def test_split_text_uses_clause_boundaries():
    text = "第一句话，第二句话，第三句话，第四句话，第五句话。"
    parts = _split_text(text, 12)
    assert all(len(p) <= 16 for p in parts)
    assert parts
    assert parts[0].endswith(("，", "。"))


def test_idle_interval_bounds():
    assert _idle_interval(0) == 0
    assert _idle_interval(10) == 5
    assert _idle_interval(900) == 60


def test_kokoro_unload_keeps_model_available():
    engine = KokoroEngine(TtsSettings(piper_enabled=False))
    engine._model = object()
    engine._pipe = object()
    engine.mark_available()
    engine.unload()
    assert engine.ready is False
    assert engine.available is True


def test_piper_voice_cache_is_bounded(tmp_path):
    from speech_tts_worker.piper_engine import PiperEngine
    engine = PiperEngine(TtsSettings(piper_dir=str(tmp_path), piper_max_loaded_voices=2))
    engine._remember("a", object())
    engine._remember("b", object())
    engine._remember("c", object())
    assert list(engine._voices) == ["b", "c"]
