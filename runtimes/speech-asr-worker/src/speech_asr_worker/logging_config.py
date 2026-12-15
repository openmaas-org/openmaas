"""ASR worker 文本键值日志配置。"""

from __future__ import annotations

import logging
import os


class _ServiceFilter(logging.Filter):
    """给每条日志附加服务名。"""

    def __init__(self, service: str) -> None:
        super().__init__()
        self._service = service

    def filter(self, record: logging.LogRecord) -> bool:
        record.service = self._service
        return True


class _SuppressProbeNoiseFilter(logging.Filter):
    """过滤健康探针/非 WebSocket 客户端产生的升级提示。"""

    def filter(self, record: logging.LogRecord) -> bool:
        message = record.getMessage()
        return ("Unsupported upgrade request" not in message
                and "No supported WebSocket library detected" not in message)


def configure_logging(service: str = "speech-asr-worker") -> None:
    """配置带时间/级别/服务名的标准输出日志，关闭健康探针访问日志。"""
    level = os.environ.get("SPEECH_LOG_LEVEL", "INFO").upper()
    handler = logging.StreamHandler()
    handler.addFilter(_ServiceFilter(service))
    handler.setFormatter(logging.Formatter(
        fmt="%(asctime)s %(levelname)s service=%(service)s logger=%(name)s %(message)s",
        datefmt="%Y-%m-%d %H:%M:%S%z",
    ))
    root = logging.getLogger()
    root.handlers.clear()
    root.addHandler(handler)
    root.setLevel(level)
    logging.getLogger("uvicorn.access").disabled = True
    logging.getLogger("uvicorn.access").propagate = False
    for noisy in ("httpx", "httpcore", "urllib3", "huggingface_hub",
                  "jieba", "argostranslate"):
        logging.getLogger(noisy).setLevel(logging.WARNING)
    logging.getLogger("uvicorn.error").addFilter(_SuppressProbeNoiseFilter())
