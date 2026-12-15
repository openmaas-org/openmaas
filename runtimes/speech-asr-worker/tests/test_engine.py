"""ASR worker 单元测试（不加载模型）。"""

from speech_asr_worker.engine import SenseVoiceEngine, _sensevoice_language, clean_transcript
from speech_asr_worker.jobs import JobStore
from speech_asr_worker.main import _idle_interval, _uses_whisper
from speech_asr_worker.whisper_engine import _join_segments, _whisper_language
from speech_asr_worker.settings import AsrSettings


def test_clean_transcript_removes_sensevoice_tags():
    assert clean_transcript("<|zh|><|NEUTRAL|><|Speech|><|withitn|>你好。") == "你好。"


def test_job_store_cancel_queued():
    store = JobStore()
    job = store.create("j1")
    assert job.status == "queued"
    store.cancel("j1")
    assert store.get("j1").status == "cancelled"


def test_job_store_cancel_running_is_intent():
    store = JobStore()
    job = store.create("j2")
    job.status = "running"
    store.cancel("j2")
    assert job.cancel_requested is True
    assert job.status == "running"


def test_idle_interval_bounds():
    assert _idle_interval(0) == 0
    assert _idle_interval(10) == 5
    assert _idle_interval(900) == 60


def test_unload_keeps_model_available():
    engine = SenseVoiceEngine(AsrSettings())
    engine._model = object()
    engine.mark_available()
    engine.unload()
    assert engine.ready is False
    assert engine.available is True


def test_new_language_engine_mapping():
    assert _sensevoice_language("ja-JP") == "ja"
    assert _sensevoice_language("ko_KR") == "ko"
    assert _sensevoice_language("yue") == "yue"
    assert _uses_whisper("auto") is True
    assert _uses_whisper("ja") is False
    assert _whisper_language("auto") is None
    assert _whisper_language("ko-KR") == "ko"


def test_whisper_text_join_respects_language_spacing():
    parts = ["こんにちは", "世界"]
    assert _join_segments(parts, "ja") == "こんにちは世界"
    assert _join_segments(["Hello", "world"], "en") == "Hello world"
    assert _join_segments(["안녕하세요", "세계"], "ko") == "안녕하세요 세계"
