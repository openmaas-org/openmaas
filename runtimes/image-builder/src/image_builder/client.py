"""与 image-service 的通信：优先 WebSocket，退化 HTTP 轮询。"""

from __future__ import annotations

import json
import logging
import random
import time
import urllib.error
import urllib.request
from typing import Any

logger = logging.getLogger(__name__)


class EventDeliveryError(Exception):
    """事件上报失败。

    :param retryable: 是否可通过重试恢复（网络错误 / 5xx / 408 / 429）；
                      非 retryable（4xx 载荷类）不应无限重试或入 spool。
    """

    def __init__(self, message: str, retryable: bool = True) -> None:
        super().__init__(message)
        self.retryable = retryable


class ImageServiceClient:
    """image-service 客户端（WS 直连为主，HTTP 兜底）。"""

    def __init__(self, base_url: str, token: str, node_id: str, name: str = "", host: str = "",
                 event_retries: int = 5, event_backoff_ms: int = 500,
                 event_max_backoff_ms: int = 8000) -> None:
        self.base = base_url.rstrip("/")
        self.token = token
        self.node_id = node_id
        self.name = name
        self.host = host
        self.event_retries = max(1, event_retries)
        self.event_backoff_ms = max(0, event_backoff_ms)
        self.event_max_backoff_ms = max(self.event_backoff_ms, event_max_backoff_ms)

    # ---- HTTP ----
    def _headers(self) -> dict[str, str]:
        headers = {"Content-Type": "application/json"}
        if self.token:
            headers["X-Internal-Token"] = self.token
        return headers

    def poll_next(self) -> dict[str, Any] | None:
        """HTTP 兜底：拉取待构建任务（仅上报 nodeId；vendor/arch/算力由服务端查节点目录为唯一事实源）。"""
        url = f"{self.base}/internal/images/builds/next?nodeId={self.node_id}"
        if self.name:
            url += f"&builder={self.name}"
        if self.host:
            url += f"&builderHost={self.host}"
        try:
            req = urllib.request.Request(url, headers=self._headers(), method="GET")
            data = json.loads(urllib.request.urlopen(req, timeout=10).read())
            return data.get("data")
        except Exception as ex:  # noqa: BLE001
            logger.warning("[IMAGE BUILDER] poll failed: %s", ex)
            return None

    def post_event(self, build_id: str, event: dict[str, Any]) -> None:
        """HTTP 上报事件（指数退避 + 抖动重试）。

        :raises EventDeliveryError: 重试耗尽（retryable 标识是否可恢复）
        """
        url = f"{self.base}/internal/images/builds/{build_id}/events"
        data = json.dumps(event, ensure_ascii=False).encode("utf-8")
        attempt = 0
        while True:
            attempt += 1
            try:
                req = urllib.request.Request(url, data=data, headers=self._headers(), method="POST")
                urllib.request.urlopen(req, timeout=10).read()
                return
            except urllib.error.HTTPError as ex:
                retryable = ex.code >= 500 or ex.code in (408, 429)
                if not retryable or attempt >= self.event_retries:
                    raise EventDeliveryError(f"HTTP {ex.code}", retryable=retryable) from ex
                logger.warning("[IMAGE BUILDER] event HTTP %s build=%s retry=%d/%d",
                               ex.code, build_id, attempt, self.event_retries)
            except (urllib.error.URLError, TimeoutError, ConnectionError, OSError) as ex:
                if attempt >= self.event_retries:
                    raise EventDeliveryError(str(ex), retryable=True) from ex
                logger.warning("[IMAGE BUILDER] event report retry=%d/%d build=%s: %s",
                               attempt, self.event_retries, build_id, ex)
            self._sleep_backoff(attempt)

    def _sleep_backoff(self, attempt: int) -> None:
        """指数退避（含 ±50% 抖动）。"""
        delay_ms = min(self.event_max_backoff_ms, self.event_backoff_ms * (2 ** (attempt - 1)))
        time.sleep(delay_ms * (0.5 + random.random()) / 1000.0)
