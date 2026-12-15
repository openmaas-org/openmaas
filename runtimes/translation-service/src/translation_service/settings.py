"""翻译服务配置。"""

from __future__ import annotations

from pydantic_settings import BaseSettings, SettingsConfigDict


class TranslationSettings(BaseSettings):
    """服务级配置；模型方向由 manifest 决定。"""

    model_config = SettingsConfigDict(env_prefix="TRANSLATION_", extra="ignore")

    host: str = "0.0.0.0"
    port: int = 8010
    manifest_path: str = "/models/translation/manifest.json"
    max_chars: int = 5000
    max_sentences: int = 200
    max_sentence_chars: int = 500
    llm_max_chars: int = 3000
    request_timeout_seconds: int = 15
    glossary_path: str = "/models/translation/glossary.json"
    feedback_path: str = "/models/translation/feedback.jsonl"
    worker_url: str = ""
    worker_timeout_seconds: float = 60.0
    llm_base_url: str = ""
    require_commercial: bool = False
    allow_degraded: bool = True
    default_mode: str = "auto"
    max_concurrent_requests: int = 4
    queue_timeout_seconds: float = 60.0
    redis_url: str = ""
    job_ttl_seconds: int = 86400
    job_gpu_deadline_seconds: float = 30.0
    job_cpu_fallback_enabled: bool = True
    hot_pairs: str = "en->zh-CN,zh-CN->en"
    hot_modes: str = "standard"
    models_available: bool = True

    def hot_mode_list(self) -> set[str]:
        """解析预加载模式；空列表表示不按模式过滤。"""
        return {item.strip() for item in self.hot_modes.split(",") if item.strip()}

    def hot_pair_list(self) -> list[tuple[str, str]]:
        """解析热门方向配置。"""
        result: list[tuple[str, str]] = []
        for raw in self.hot_pairs.split(","):
            item = raw.strip()
            if not item or "->" not in item:
                continue
            source, target = item.split("->", 1)
            if source and target:
                result.append((source.strip(), target.strip()))
        return result
