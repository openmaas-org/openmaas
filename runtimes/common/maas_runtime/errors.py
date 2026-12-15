# AI-MaaS - AI Model as a Service Platform
# Copyright (c) 2026 清如许 <solomonxu@163.com>
# SPDX-License-Identifier: Apache-2.0

"""运行时异常与 WS 错误码映射。"""

from __future__ import annotations

from maas_runtime.protocol import ErrorCode


class RuntimeTaskError(Exception):
    """任务执行失败，可携带 WS 错误码。"""

    def __init__(self, code: ErrorCode, message: str, detail: str | None = None) -> None:
        super().__init__(message)
        self.code = code
        self.message = message
        self.detail = detail

    @property
    def retryable(self) -> bool:
        return self.code.retryable
