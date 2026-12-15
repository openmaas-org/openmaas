"""Piper CPU 英语 TTS 适配（GPL 运行时，按需启用）。"""

from __future__ import annotations

import gc
import hashlib
import io
import threading
from collections import OrderedDict
from pathlib import Path

import numpy as np
import soundfile as sf

from speech_tts_worker.engine import Speech, TextTooLong, VoiceNotFound
from speech_tts_worker.settings import TtsSettings

# 多说话人音色的默认角色映射；单说话人音色保持 None。
_SPEAKER_IDS = {
    "es_ES-sharvard-medium": 1,
    "et_EE-news-medium": 2,   # Mari
    "kk_KZ-issai-high": 4,    # F1
}


class PiperEngine:
    """按 voice 懒加载 Piper ONNX 音色；模型目录只读。"""

    def __init__(self, settings: TtsSettings) -> None:
        self._settings = settings
        self._voice_paths: dict[str, Path] = {}
        self._voices: OrderedDict[str, object] = OrderedDict()
        self._lock = threading.Lock()
        self._ready = False
        self._available = False
        self._scan()

    def _scan(self) -> None:
        directory = Path(self._settings.piper_dir)
        if not directory.is_dir():
            return
        for model in sorted(directory.glob("*.onnx")):
            config = model.with_suffix(model.suffix + ".json")
            if config.is_file():
                self._voice_paths[model.stem] = model

    @property
    def voices(self) -> set[str]:
        return set(self._voice_paths)

    @property
    def ready(self) -> bool:
        """模型当前已加载，可立即推理。"""
        return self._ready

    @property
    def available(self) -> bool:
        """模型至少成功加载过一次；空闲卸载后仍为 True。"""
        return self._available

    def mark_available(self) -> None:
        """标记加载与预热成功。"""
        self._available = True

    def mark_unavailable(self) -> None:
        """标记加载/预热失败。"""
        self._available = False

    def unload(self) -> None:
        """释放所有已加载音色；调用方需保证当前无任务。"""
        with self._lock:
            if not self._voices:
                return
            self._voices.clear()
            self._ready = False
        gc.collect()

    def load(self) -> None:
        if self._ready:
            return
        if not self._voice_paths:
            return
        from piper import PiperVoice  # 延迟导入；未安装 Piper 时不影响 Kokoro
        with self._lock:
            first = next(iter(self._voice_paths.values()))
            self._remember(first.stem, PiperVoice.load(str(first)))
            self._ready = True

    def warmup(self) -> None:
        if not self._ready:
            return
        voice = next(iter(self._voices.values()))
        list(voice.synthesize("Speech synthesis warmup."))

    def synthesize(self, text: str, voice_id: str, speed: float) -> Speech:
        if voice_id not in self._voice_paths:
            raise VoiceNotFound("不支持的音色")
        if len(text) > self._settings.max_chars:
            raise TextTooLong(f"文本超过 {self._settings.max_chars} 字限制")
        voice = self._voice(voice_id)
        from piper import SynthesisConfig
        speaker_id = _SPEAKER_IDS.get(voice_id)
        chunks = list(voice.synthesize(text, syn_config=SynthesisConfig(
            speaker_id=speaker_id,
            length_scale=1.0 / max(0.5, min(2.0, speed)))))
        if not chunks:
            raise RuntimeError("TTS produced no audio")
        audio = np.concatenate([c.audio_float_array for c in chunks])
        duration = len(audio) / chunks[0].sample_rate
        if duration > self._settings.max_audio_seconds:
            raise TextTooLong(f"合成音频超过 {self._settings.max_audio_seconds} 秒限制")
        buf = io.BytesIO()
        sf.write(buf, audio, chunks[0].sample_rate, format="WAV", subtype="PCM_16")
        wav = buf.getvalue()
        return Speech(wav=wav, audio_seconds=round(duration, 3),
                      sha256=hashlib.sha256(wav).hexdigest())

    def _voice(self, voice_id: str):
        voice = self._voices.get(voice_id)
        if voice is not None:
            self._voices.move_to_end(voice_id)
            return voice
        with self._lock:
            voice = self._voices.get(voice_id)
            if voice is None:
                from piper import PiperVoice
                voice = PiperVoice.load(str(self._voice_paths[voice_id]))
                self._remember(voice_id, voice)
            else:
                self._voices.move_to_end(voice_id)
            return voice

    def _remember(self, voice_id: str, voice: object) -> None:
        """记录最近使用音色，并按容量淘汰最久未用音色；调用方需持锁。"""
        self._voices[voice_id] = voice
        self._voices.move_to_end(voice_id)
        limit = max(1, self._settings.piper_max_loaded_voices)
        while len(self._voices) > limit:
            self._voices.popitem(last=False)
