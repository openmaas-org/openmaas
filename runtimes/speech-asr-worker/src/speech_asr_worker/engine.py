"""SenseVoiceSmall 推理适配。"""

from __future__ import annotations

import gc
import re
import threading
from dataclasses import dataclass

from speech_asr_worker.settings import AsrSettings


class AudioTooLong(ValueError):
    """音频超过单文件时长限制。"""


class AudioDecodeError(ValueError):
    """音频无法解码。"""


@dataclass(frozen=True)
class Transcript:
    """转写结果。"""

    text: str
    audio_seconds: float


class SenseVoiceEngine:
    """SenseVoiceSmall 推理适配；支持空闲卸载与按需重载。"""

    def __init__(self, settings: AsrSettings) -> None:
        self._settings = settings
        self._model = None
        self._available = False
        self._lock = threading.Lock()

    @property
    def ready(self) -> bool:
        """模型当前已加载，可立即推理。"""
        return self._model is not None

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
        """释放模型引用与 GPU 缓存；调用方需保证当前无任务。"""
        with self._lock:
            if self._model is None:
                return
            self._model = None
        _release_memory()

    def load(self) -> None:
        """加载模型；失败向上抛出，由 /readyz 反映。"""
        if self._model is not None:
            return
        from funasr import AutoModel

        with self._lock:
            if self._model is None:
                self._model = AutoModel(
                    model=self._settings.model_dir,
                    trust_remote_code=False,
                    device=self._settings.device,
                    disable_update=True,
                )

    def warmup(self) -> None:
        """用 1s 静音触发首次 kernel/编译，避免首请求承担冷启动。"""
        import numpy as np

        if self._model is None:
            return
        self._model.generate(
            input=np.zeros(16000, dtype=np.float32),
            cache={},
            language="zh",
            use_itn=True,
            batch_size_s=60,
            merge_vad=True,
            merge_length_s=15,
        )

    def transcribe(self, path: str, language: str = "zh-CN") -> Transcript:
        """解码并转写；时长在 worker 侧再次校验。"""
        sense_language = _sensevoice_language(language)
        try:
            audio = _decode_16k_mono(path)
        except Exception as exc:  # noqa: BLE001 - 统一映射为可读错误
            raise AudioDecodeError("音频解码失败") from exc
        duration = len(audio) / 16000.0
        if duration > self._settings.max_audio_seconds:
            raise AudioTooLong(
                f"音频超过 {self._settings.max_audio_seconds} 秒限制")
        if self._model is None:
            raise RuntimeError("ASR model not loaded")
        result = self._model.generate(
            input=audio,
            cache={},
            language=sense_language,
            use_itn=True,
            batch_size_s=60,
            merge_vad=True,
            merge_length_s=15,
        )
        text = clean_transcript(result[0]["text"])
        return Transcript(text=text, audio_seconds=round(duration, 3))


def _sensevoice_language(language: str) -> str:
    """把 BCP-47 语言码映射为 SenseVoice 语言码。"""
    value = (language or "zh-CN").lower()
    if value.startswith("en"):
        return "en"
    if value.startswith("auto"):
        return "auto"
    if value.startswith("zh"):
        return "zh"
    if value.startswith("ja"):
        return "ja"
    if value.startswith("ko"):
        return "ko"
    if value.startswith("yue"):
        return "yue"
    raise ValueError(f"unsupported ASR language: {language}")


def _decode_16k_mono(path: str):
    """用 PyAV 解码为 16k 单声道 float32，覆盖 wav/mp3/m4a/flac/ogg。"""
    import av
    import numpy as np

    container = av.open(path)
    stream = container.streams.audio[0]
    resampler = av.AudioResampler(format="s16", layout="mono", rate=16000)
    chunks = []
    for frame in container.decode(stream):
        for out in resampler.resample(frame):
            chunks.append(out.to_ndarray().reshape(-1))
    for out in resampler.resample(None):
        chunks.append(out.to_ndarray().reshape(-1))
    if not chunks:
        raise AudioDecodeError("音频为空")
    return np.concatenate(chunks).astype(np.float32) / 32768.0


def clean_transcript(text: str) -> str:
    """去掉 SenseVoice 标签和多余空白。"""
    cleaned = re.sub(r"<\|[^|]+\|>", "", text or "")
    return cleaned.strip()


def _release_memory() -> None:
    """释放 PyTorch 缓存与 glibc 线程 arena；失败不影响卸载主流程。"""
    try:
        import torch

        host_empty = getattr(torch._C, "_host_emptyCache", None)
        if host_empty is not None:
            host_empty()
        if torch.cuda.is_available():
            torch.cuda.empty_cache()
            torch.cuda.ipc_collect()
    except Exception:  # noqa: BLE001 - 可选依赖/设备释放失败
        pass
    gc.collect()
    try:
        import ctypes

        ctypes.CDLL("libc.so.6").malloc_trim(0)
    except Exception:  # noqa: BLE001 - 非 glibc 环境忽略
        pass
