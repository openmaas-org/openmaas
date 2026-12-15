"""翻译服务错误。"""

from __future__ import annotations


class TranslationError(Exception):
    """可映射为 HTTP 错误的业务异常。"""

    def __init__(self, code: str, message: str, status_code: int) -> None:
        super().__init__(message)
        self.code = code
        self.message = message
        self.status_code = status_code
