"""事件上报器：重试（client）+ 终态事件本地 spool 兜底（崩溃/长时间不可达后回放）。"""

from __future__ import annotations

import json
import logging
import os
import time
import uuid
from typing import Any, Callable

from image_builder.client import EventDeliveryError, ImageServiceClient

logger = logging.getLogger(__name__)


class EventReporter:
    """构建事件上报：非终态尽力而为，终态（result/error）失败落盘、启动/任务间回放。"""

    def __init__(self, client: ImageServiceClient, spool_dir: str,
                 durable_types: tuple[str, ...] = ("result", "error")) -> None:
        self._client = client
        self._spool_dir = spool_dir or ""
        self._durable = frozenset(durable_types)

    def emitter(self, build_id: str) -> Callable[[str, dict[str, Any]], None]:
        """生成与 executor 兼容的 emit(type, payload)。"""
        def _emit(event_type: str, payload: dict[str, Any]) -> None:
            self.emit(build_id, event_type, payload)
        return _emit

    def emit(self, build_id: str, event_type: str, payload: dict[str, Any]) -> None:
        """上报单事件；终态事件重试耗尽后写入 spool。"""
        event = {"type": event_type, **payload}
        try:
            self._client.post_event(build_id, event)
        except EventDeliveryError as ex:
            if ex.retryable and event_type in self._durable:
                self._spool(build_id, event)
                logger.warning("[IMAGE BUILDER] event spooled build=%s type=%s: %s",
                               build_id, event_type, ex)
            else:
                logger.error("[IMAGE BUILDER] event dropped build=%s type=%s retryable=%s: %s",
                             build_id, event_type, ex.retryable, ex)

    def flush(self) -> int:
        """回放 spool 中的事件；返回成功投递数。服务端不可达时保留文件待下次。"""
        if not self._spool_dir or not os.path.isdir(self._spool_dir):
            return 0
        delivered = 0
        for name in sorted(os.listdir(self._spool_dir)):
            if not name.endswith(".json"):
                continue
            path = os.path.join(self._spool_dir, name)
            try:
                with open(path, "r", encoding="utf-8") as fh:
                    record = json.load(fh)
            except Exception as ex:  # noqa: BLE001 - 损坏文件直接清理
                logger.warning("[IMAGE BUILDER] spool unreadable %s: %s", path, ex)
                _remove(path)
                continue
            try:
                self._client.post_event(str(record.get("buildId")), record.get("event") or {})
                _remove(path)
                delivered += 1
            except EventDeliveryError as ex:
                if ex.retryable:
                    logger.warning("[IMAGE BUILDER] spool flush deferred build=%s: %s",
                                   record.get("buildId"), ex)
                    break
                logger.error("[IMAGE BUILDER] spool event dropped build=%s: %s",
                             record.get("buildId"), ex)
                _remove(path)
        if delivered > 0:
            logger.info("[IMAGE BUILDER] spool flushed %d event(s)", delivered)
        return delivered

    def _spool(self, build_id: str, event: dict[str, Any]) -> None:
        """原子写入 spool 文件。"""
        try:
            os.makedirs(self._spool_dir, exist_ok=True)
            name = f"{int(time.time() * 1000)}-{build_id}-{uuid.uuid4().hex[:8]}.json"
            path = os.path.join(self._spool_dir, name)
            tmp = path + ".tmp"
            with open(tmp, "w", encoding="utf-8") as fh:
                json.dump({"buildId": build_id, "event": event}, fh, ensure_ascii=False)
            os.replace(tmp, path)
        except Exception as ex:  # noqa: BLE001 - spool 失败不影响主流程
            logger.error("[IMAGE BUILDER] spool write failed build=%s: %s", build_id, ex)


def _remove(path: str) -> None:
    try:
        os.remove(path)
    except OSError:
        pass
