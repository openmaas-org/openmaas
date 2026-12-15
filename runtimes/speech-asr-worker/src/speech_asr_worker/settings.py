"""ASR worker 配置。"""

from __future__ import annotations

from pydantic_settings import BaseSettings, SettingsConfigDict


class AsrSettings(BaseSettings):
    """环境变量前缀 ``SPEECH_ASR_``。"""

    model_dir: str = "/models/sensevoice-small"
    device: str = "cuda:0"
    max_audio_seconds: int = 300
    max_input_bytes: int = 50 * 1024 * 1024
    port: int = 8002
    worker_id: str = "speech-asr-worker-1"
    idle_unload_seconds: int = 900
    job_timeout_seconds: int = 300
    max_concurrent_jobs: int = 1
    job_store_ttl_seconds: int = 900
    max_jobs: int = 1000
    whisper_enabled: bool = True
    whisper_model: str = "small"
    whisper_device: str = "cpu"
    whisper_compute_type: str = "int8"
    whisper_download_root: str = "/models/faster-whisper"
    gpu_lease_enabled: bool = False
    gpu_governor_uri: str = "http://maas-gateway:8080"
    gpu_lease_max_wait_ms: int = 300000
    gpu_lease_poll_ms: int = 2000
    gpu_lease_ttl_s: int = 600
    gpu_lease_heartbeat_s: int = 60
    gpu_base_mb: int = 512
    gpu_model_mb: int = 2048
    gpu_qos_enabled: bool = True
    gpu_qos_uri: str = "http://maas-gateway:8080"
    gpu_qos_ttl_s: int = 90
    gpu_qos_heartbeat_s: int = 15
    gpu_qos_priority: int = 10
    gpu_qos_deadline_ms: int = 30000

    model_config = SettingsConfigDict(env_prefix="SPEECH_ASR_", extra="ignore")
