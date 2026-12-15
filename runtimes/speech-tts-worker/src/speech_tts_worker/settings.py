"""TTS worker 配置。"""

from __future__ import annotations

from pydantic_settings import BaseSettings, SettingsConfigDict


class TtsSettings(BaseSettings):
    """环境变量前缀 ``SPEECH_TTS_``。"""

    model_repo: str = "hexgrad/Kokoro-82M-v1.1-zh"
    piper_enabled: bool = True
    piper_dir: str = "/models/piper"
    piper_max_loaded_voices: int = 4
    port: int = 8003
    cpu_threads: int = 16
    max_chars: int = 200
    max_audio_seconds: int = 120
    worker_id: str = "speech-tts-worker-1"
    idle_unload_seconds: int = 900
    job_timeout_seconds: int = 180
    max_concurrent_jobs: int = 1
    job_store_ttl_seconds: int = 900
    max_jobs: int = 1000

    model_config = SettingsConfigDict(env_prefix="SPEECH_TTS_", extra="ignore")
