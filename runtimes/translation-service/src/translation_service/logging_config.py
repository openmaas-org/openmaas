"""翻译服务标准日志配置。"""

from __future__ import annotations

import logging
import logging.config
import os


def configure_logging() -> None:
    """统一日志格式；所有时间使用部署时区。"""
    level = os.environ.get("MAAS_LOG_LEVEL", "INFO").upper()
    formatter = {
        "format": "%(asctime)s %(levelname)s %(name)s:%(lineno)d %(message)s",
        "datefmt": "%Y-%m-%d %H:%M:%S",
    }
    logging.config.dictConfig({
        "version": 1,
        "disable_existing_loggers": False,
        "formatters": {"standard": formatter},
        "handlers": {
            "default": {
                "class": "logging.StreamHandler",
                "formatter": "standard",
                "stream": "ext://sys.stdout",
            }
        },
        "root": {"handlers": ["default"], "level": level},
        "loggers": {
            "uvicorn": {"handlers": ["default"], "level": level, "propagate": False},
            "uvicorn.error": {"handlers": ["default"], "level": level, "propagate": False},
            "uvicorn.access": {"handlers": ["default"], "level": "WARNING", "propagate": False},
            # 不把 Argos 的原文/译文调试输出写入服务日志
            "argostranslate": {"handlers": ["default"], "level": "WARNING", "propagate": False},
            "argostranslate.utils": {"handlers": ["default"], "level": "WARNING", "propagate": False},
        },
    })
