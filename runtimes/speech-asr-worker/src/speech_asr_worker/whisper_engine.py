"""faster-whisper 多语言 ASR 适配（CPU）。"""

from __future__ import annotations

import gc
import logging
import threading
from dataclasses import dataclass

from speech_asr_worker.engine import AudioDecodeError, AudioTooLong, _decode_16k_mono
from speech_asr_worker.settings import AsrSettings

logger = logging.getLogger(__name__)


@dataclass(frozen=True)
class WhisperTranscript:
    """Whisper 转写结果。"""

    text: str
    audio_seconds: float
    detected_language: str | None
    detected_language_probability: float | None = None


@dataclass(frozen=True)
class DetectedLanguage:
    """Whisper 语言探测结果。"""

    language: str
    probability: float
    audio_seconds: float


class WhisperEngine:
    """faster-whisper CPU 引擎；按需加载，避免与 GPU 任务争抢。"""

    def __init__(self, settings: AsrSettings) -> None:
        self._settings = settings
        self._model = None
        self._lock = threading.Lock()

    @property
    def ready(self) -> bool:
        return self._model is not None

    def load(self) -> None:
        if self._model is not None:
            return
        from faster_whisper import WhisperModel  # noqa: PLC0415

        with self._lock:
            if self._model is not None:
                return
            self._model = WhisperModel(
                self._settings.whisper_model,
                device=self._settings.whisper_device,
                compute_type=self._settings.whisper_compute_type,
                download_root=self._settings.whisper_download_root,
            )
            logger.info("[SPEECH ASR WORKER] event=asr.whisper.loaded model=%s device=%s",
                        self._settings.whisper_model, self._settings.whisper_device)

    def detect_language(self, path: str) -> DetectedLanguage:
        """仅探测语言，不生成转写文本。"""
        if self._model is None:
            raise RuntimeError("whisper model not loaded")
        try:
            audio = _decode_16k_mono(path)
        except Exception as exc:  # noqa: BLE001
            raise AudioDecodeError("音频解码失败") from exc
        duration = len(audio) / 16000.0
        if duration > self._settings.max_audio_seconds:
            raise AudioTooLong(
                f"音频超过 {self._settings.max_audio_seconds} 秒限制")
        language, probability, _ = self._model.detect_language(
            audio=audio, vad_filter=True)
        return DetectedLanguage(
            language=(language or "").replace("_", "-").lower(),
            probability=float(probability),
            audio_seconds=round(duration, 3))

    def unload(self) -> None:
        with self._lock:
            self._model = None
        gc.collect()

    def transcribe(self, path: str, language: str, vad_filter: bool = True) -> WhisperTranscript:
        if self._model is None:
            raise RuntimeError("whisper model not loaded")
        code = _whisper_language(language)
        try:
            audio = _decode_16k_mono(path)
        except Exception as exc:  # noqa: BLE001 - 统一映射为可读错误
            raise AudioDecodeError("音频解码失败") from exc
        duration = len(audio) / 16000.0
        if duration > self._settings.max_audio_seconds:
            raise AudioTooLong(
                f"音频超过 {self._settings.max_audio_seconds} 秒限制")
        segments, info = self._model.transcribe(
            audio, language=code, beam_size=1, vad_filter=vad_filter)
        detected = (info.language or code or "").replace("_", "-").lower()
        text = _join_segments([segment.text for segment in segments], detected)
        return WhisperTranscript(
            text=text, audio_seconds=round(duration, 3),
            detected_language=detected or None,
            detected_language_probability=getattr(info, "language_probability", None))


def _join_segments(parts: list[str], language: str) -> str:
    """按语言拼接 Whisper 分段；中日粤不加空格，其他语言补空格。"""
    texts = [part.strip() for part in parts if part and part.strip()]
    if not texts:
        return ""
    if (language or "").lower().startswith(("zh", "ja", "yue")):
        return "".join(texts)
    return " ".join(texts)


def _whisper_language(language: str) -> str | None:
    value = (language or "en").replace("_", "-").lower()
    if value.startswith("auto"):
        return None
    if value.startswith("pt"):
        return "pt"
    if value.startswith("zh"):
        return "zh"
    if value.startswith("en"):
        return "en"
    if value.startswith("fr"):
        return "fr"
    if value.startswith("de"):
        return "de"
    if value.startswith("es"):
        return "es"
    if value.startswith("ru"):
        return "ru"
    if value.startswith("ar"):
        return "ar"
    if value.startswith("ja"):
        return "ja"
    if value.startswith("ko"):
        return "ko"
    if value.startswith("it"):
        return "it"
    if value.startswith("nl"):
        return "nl"
    if value.startswith("pl"):
        return "pl"
    if value.startswith("tr"):
        return "tr"
    if value.startswith("vi"):
        return "vi"
    if value.startswith("cs"):
        return "cs"
    if value.startswith("sv"):
        return "sv"
    if value.startswith("da"):
        return "da"
    if value.startswith("nb") or value.startswith("no"):
        return "no"
    if value.startswith("fi"):
        return "fi"
    if value.startswith("hu"):
        return "hu"
    if value.startswith("ro"):
        return "ro"
    if value.startswith("sk"):
        return "sk"
    if value.startswith("sl"):
        return "sl"
    if value.startswith("sq"):
        return "sq"
    if value.startswith("sr"):
        return "sr"
    if value.startswith("lb"):
        return "lb"
    if value.startswith("ca"):
        return "ca"
    if value.startswith("uk"):
        return "uk"
    if value.startswith("el"):
        return "el"
    if value.startswith("bg"):
        return "bg"
    if value.startswith("fa"):
        return "fa"
    if value.startswith("bn"):
        return "bn"
    if value.startswith("ur"):
        return "ur"
    if value.startswith("ne"):
        return "ne"
    if value.startswith("mr"):
        return "mr"
    if value.startswith("te"):
        return "te"
    if value.startswith("he"):
        return "he"
    if value.startswith("hi"):
        return "hi"
    if value.startswith("th"):
        return "th"
    raise ValueError(f"unsupported ASR language: {language}")
