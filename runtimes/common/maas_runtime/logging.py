# AI-MaaS - AI Model as a Service Platform
# Copyright (c) 2026 清如许 <solomonxu@163.com>
# SPDX-License-Identifier: Apache-2.0

"""结构化日志：优先 structlog，缺失时回退标准库。"""

from __future__ import annotations

import logging
from typing import Any


def get_logger(name: str) -> logging.Logger:
    try:
        import structlog  # type: ignore

        return structlog.get_logger(name)  # type: ignore[return-value]
    except ImportError:
        return logging.getLogger(name)


def bind(**kwargs: Any) -> None:
    try:
        import structlog  # type: ignore

        structlog.contextvars.bind_contextvars(**kwargs)
    except ImportError:
        pass
