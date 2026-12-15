"""Kokoro-82M-v1.1-zh 推理适配。"""

from __future__ import annotations

import gc
import io
import hashlib
import re
import threading
from dataclasses import dataclass

import jieba
import numpy as np
import soundfile as sf
import torch
from kokoro import KModel, KPipeline

from speech_tts_worker.settings import TtsSettings


class TextTooLong(ValueError):
    """文本超过限制。"""


class VoiceNotFound(ValueError):
    """音色不支持。"""


@dataclass(frozen=True)
class Speech:
    """合成结果。"""

    wav: bytes
    audio_seconds: float
    sha256: str


class KokoroEngine:
    """Kokoro 推理适配；支持空闲卸载与按需重载。"""

    VOICES = {"zf_001", "zm_010"}

    def __init__(self, settings: TtsSettings) -> None:
        self._settings = settings
        self._model = None
        self._pipe = None
        self._available = False
        self._lock = threading.Lock()

    @property
    def ready(self) -> bool:
        """模型当前已加载，可立即推理。"""
        return self._pipe is not None

    @property
    def available(self) -> bool:
        """模型至少成功加载过一次；空闲卸载后仍为 True。"""
        return self._available

    def mark_available(self) -> None:
        """标记加载与预热成功；/readyz 据此判断可服务。"""
        self._available = True

    def mark_unavailable(self) -> None:
        """标记加载/预热失败，恢复前 /readyz 返回 503。"""
        self._available = False

    def unload(self) -> None:
        """释放模型与 pipeline 引用；调用方需保证当前无任务。"""
        with self._lock:
            if self._pipe is None and self._model is None:
                return
            self._pipe = None
            self._model = None
        _release_memory()

    def load(self) -> None:
        """加载模型与 pipeline。"""
        if self._pipe is not None:
            return
        torch.set_num_threads(max(1, self._settings.cpu_threads))
        with self._lock:
            if self._pipe is None:
                self._model = KModel(repo_id=self._settings.model_repo).to("cpu").eval()
                self._pipe = KPipeline(lang_code="z", repo_id=self._settings.model_repo,
                                       model=self._model)

    def warmup(self) -> None:
        """预热首句，避免首请求承担初始化。"""
        if self._pipe is not None:
            self.synthesize("语音合成预热。", "zf_001", 1.0)

    def synthesize(self, text: str, voice_id: str, speed: float) -> Speech:
        """合成 WAV；文本分片使用句末标点 + 词边界。"""
        if voice_id not in self.VOICES:
            raise VoiceNotFound("不支持的音色")
        if len(text) > self._settings.max_chars:
            raise TextTooLong(f"文本超过 {self._settings.max_chars} 字限制")
        if self._pipe is None:
            raise RuntimeError("TTS model not loaded")
        chunks = []
        for sentence in _split_text(text, 180):
            for result in self._pipe(sentence, voice=voice_id, speed=float(speed)):
                chunks.append(np.asarray(result.audio, dtype=np.float32))
        if not chunks:
            raise RuntimeError("TTS produced no audio")
        audio = np.concatenate(chunks)
        duration = len(audio) / 24000.0
        if duration > self._settings.max_audio_seconds:
            raise TextTooLong(f"合成音频超过 {self._settings.max_audio_seconds} 秒限制")
        buf = io.BytesIO()
        sf.write(buf, audio, 24000, format="WAV", subtype="PCM_16")
        wav = buf.getvalue()
        return Speech(wav=wav, audio_seconds=round(duration, 3),
                      sha256=hashlib.sha256(wav).hexdigest())


def _split_text(text: str, max_chars: int) -> list[str]:
    """句末标点切句，再按 jieba 词边界累积到约 max_chars。"""
    sentences = [p for p in re.split(r"(?<=[。！？!?；;，,、：:])", text) if p.strip()]
    out = []
    for sentence in sentences:
        buf = ""
        for word in jieba.lcut(sentence):
            if buf and len(buf) + len(word) > max_chars:
                out.append(buf)
                buf = word
            else:
                buf += word
        if buf:
            out.append(buf)
    return out


def _release_memory() -> None:
    """释放 PyTorch 缓存与 glibc 线程 arena；失败不影响卸载主流程。"""
    try:
        host_empty = getattr(torch._C, "_host_emptyCache", None)
        if host_empty is not None:
            host_empty()
        if torch.cuda.is_available():
            torch.cuda.empty_cache()
    except Exception:  # noqa: BLE001 - CPU 模式/无 GPU 时忽略
        pass
    gc.collect()
    try:
        import ctypes

        ctypes.CDLL("libc.so.6").malloc_trim(0)
    except Exception:  # noqa: BLE001 - 非 glibc 环境忽略
        pass
