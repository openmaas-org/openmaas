"""译文质量反馈存储。

反馈只保存方向、路线、引擎、问题类型和可选说明，不保存原文/译文，
避免把小工具里的敏感文本写入反馈文件。
"""

from __future__ import annotations

import json
import threading
import uuid
from datetime import datetime, timezone
from pathlib import Path


class FeedbackStore:
    """追加写入 JSONL 的反馈存储；按需创建父目录。"""

    def __init__(self, path: str | Path) -> None:
        self._path = Path(path)
        self._lock = threading.Lock()

    @property
    def path(self) -> Path:
        """反馈文件路径。"""
        return self._path

    def append(self, payload: dict) -> str:
        """写入一条反馈并返回 feedbackId；文件不可写时抛出 OSError。"""
        feedback_id = uuid.uuid4().hex
        record = {
            "feedbackId": feedback_id,
            "createdAt": datetime.now(timezone.utc).isoformat(),
            **payload,
        }
        line = json.dumps(record, ensure_ascii=False, separators=(",", ":"))
        with self._lock:
            self._path.parent.mkdir(parents=True, exist_ok=True)
            with self._path.open("a", encoding="utf-8") as file:
                file.write(line + "\n")
                file.flush()
        return feedback_id
