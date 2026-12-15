"""作业事件 SDK 与解析（stdout JSON Lines）。

契约：docs/protocol/runtime/job-event.schema.json（每行一个对象；type∈progress/log/result/error）。
作业镜像用 :class:`JobEmitter` 输出事件；node-agent 用 :func:`parse_event` 解析并 :func:`to_task`
映射为既有 WS `TASK_*` 语义。

设计：不依赖第三方校验库；字段做轻量校验，非法事件抛 ValueError（解析侧降级为纯文本日志）。
"""

from __future__ import annotations

import enum
import json
import os
import sys
from datetime import datetime
from typing import Any, Iterable, Iterator, Mapping, Optional, TextIO

# 与 job-event.schema.json 保持一致
TYPES = ("progress", "log", "result", "error")
LEVELS = ("DEBUG", "INFO", "WARN", "ERROR")
STATUSES = ("succeeded", "failed", "cancelled")

# 错误映射到 WS errorInfo（errorCode 为整数枚举）；默认为内部错误 5000
DEFAULT_ERROR_CODE = 5000


def _coerce_code(code: Any) -> Optional[int]:
    """把错误码统一为纯整数（兼容 int-Enum / int / 数值字符串）；无法解析返回 None。"""
    if code is None or isinstance(code, bool):  # bool 是 int 子类，拒绝
        return None
    if isinstance(code, enum.Enum):             # 先于 int：int-Enum 也是 int 实例
        value = code.value
        return value if isinstance(value, int) and not isinstance(value, bool) else None
    if isinstance(code, int):
        return code
    if isinstance(code, str):
        s = code.strip()
        return int(s) if s.lstrip("-").isdigit() else None
    return None


def _now_iso() -> str:
    """本地时区 ISO 时间戳。"""
    return datetime.now().astimezone().isoformat()


def _require(cond: bool, message: str) -> None:
    if not cond:
        raise ValueError(message)


def _int_in_range(value: Any, lo: int, hi: int, name: str) -> int:
    _require(isinstance(value, int) and not isinstance(value, bool), f"{name} 必须为整数")
    _require(lo <= value <= hi, f"{name} 超出范围 [{lo},{hi}]")
    return value


def build_progress(phase: str, progress: int, *, step: Optional[int] = None,
                   total_steps: Optional[int] = None, metrics: Optional[Mapping] = None,
                   eta_seconds: Optional[int] = None, job_id: Optional[str] = None,
                   ts: Optional[str] = None) -> dict:
    """构造 progress 事件。"""
    _require(isinstance(phase, str) and phase.strip() != "", "phase 不能为空")
    _int_in_range(progress, 0, 100, "progress")
    event: dict = {"type": "progress", "ts": ts or _now_iso(), "phase": phase, "progress": progress}
    if job_id:
        event["jobId"] = job_id
    if step is not None:
        event["step"] = _int_in_range(step, 0, 1 << 31, "step")
    if total_steps is not None:
        event["totalSteps"] = _int_in_range(total_steps, 0, 1 << 31, "totalSteps")
    if metrics is not None:
        event["metrics"] = dict(metrics)
    if eta_seconds is not None:
        event["etaSeconds"] = _int_in_range(eta_seconds, 0, 1 << 31, "etaSeconds")
    return event


def build_log(level: str, message: str, *, seq: Optional[int] = None,
              job_id: Optional[str] = None, ts: Optional[str] = None) -> dict:
    """构造 log 事件。"""
    _require(level in LEVELS, f"非法 level: {level}")
    _require(isinstance(message, str), "message 必须为字符串")
    event: dict = {"type": "log", "ts": ts or _now_iso(), "level": level, "message": message}
    if job_id:
        event["jobId"] = job_id
    if seq is not None:
        event["seq"] = _int_in_range(seq, 0, 1 << 31, "seq")
    return event


def build_result(status: str, *, output_uri: Optional[str] = None, checksum: Optional[str] = None,
                 size_bytes: Optional[int] = None, metrics: Optional[Mapping] = None,
                 duration_ms: Optional[int] = None, dry_run: Optional[bool] = None,
                 job_id: Optional[str] = None, ts: Optional[str] = None) -> dict:
    """构造 result 事件。"""
    _require(status in STATUSES, f"非法 status: {status}")
    event: dict = {"type": "result", "ts": ts or _now_iso(), "status": status}
    if job_id:
        event["jobId"] = job_id
    if output_uri is not None:
        event["outputUri"] = output_uri
    if checksum is not None:
        event["checksum"] = checksum
    if size_bytes is not None:
        event["sizeBytes"] = _int_in_range(size_bytes, 0, 1 << 62, "sizeBytes")
    if metrics is not None:
        event["metrics"] = dict(metrics)
    if duration_ms is not None:
        event["durationMs"] = _int_in_range(duration_ms, 0, 1 << 62, "durationMs")
    if dry_run is not None:
        event["dryRun"] = bool(dry_run)
    return event


def build_error(message: str, *, code: Any = None, job_id: Optional[str] = None,
                ts: Optional[str] = None) -> dict:
    """构造 error 事件。

    @param code 错误码（``maas_runtime.protocol.ErrorCode`` 枚举 / int / 数值字符串）；
                省略时由 node-agent 侧映射为 5000。
    """
    _require(isinstance(message, str) and message != "", "message 不能为空")
    event: dict = {"type": "error", "ts": ts or _now_iso(), "message": message}
    if job_id:
        event["jobId"] = job_id
    code_int = _coerce_code(code)
    if code_int is not None:
        event["code"] = str(code_int)
    return event


def validate(event: Mapping[str, Any]) -> dict:
    """校验并归一化事件；非法则抛 ValueError。

    @param event 事件对象
    @return 归一化后的字典（仅保留契约字段）
    """
    _require(isinstance(event, Mapping), "event 必须为对象")
    etype = event.get("type")
    _require(etype in TYPES, f"非法 type: {etype}")
    out: dict = {"type": etype}
    if event.get("ts") is not None:
        out["ts"] = str(event["ts"])
    if event.get("jobId") is not None:
        out["jobId"] = str(event["jobId"])

    if etype == "progress":
        _require("phase" in event and str(event["phase"]).strip() != "", "progress 缺少 phase")
        out["phase"] = str(event["phase"])
        out["progress"] = _int_in_range(event.get("progress"), 0, 100, "progress")
        for key in ("step", "totalSteps", "etaSeconds"):
            if event.get(key) is not None:
                out[key] = _int_in_range(event[key], 0, 1 << 31, key)
        if event.get("metrics") is not None:
            _require(isinstance(event["metrics"], Mapping), "metrics 必须为对象")
            out["metrics"] = dict(event["metrics"])
    elif etype == "log":
        _require(event.get("level") in LEVELS, "log 缺少合法 level")
        _require(isinstance(event.get("message"), str), "log 缺少 message")
        out["level"] = event["level"]
        out["message"] = event["message"]
        if event.get("seq") is not None:
            out["seq"] = _int_in_range(event["seq"], 0, 1 << 31, "seq")
    elif etype == "result":
        _require(event.get("status") in STATUSES, "result 缺少合法 status")
        out["status"] = event["status"]
        if event.get("outputUri") is not None:
            out["outputUri"] = str(event["outputUri"])
        if event.get("checksum") is not None:
            out["checksum"] = str(event["checksum"])
        if event.get("sizeBytes") is not None:
            out["sizeBytes"] = _int_in_range(event["sizeBytes"], 0, 1 << 62, "sizeBytes")
        if event.get("metrics") is not None:
            _require(isinstance(event["metrics"], Mapping), "metrics 必须为对象")
            out["metrics"] = dict(event["metrics"])
        if event.get("durationMs") is not None:
            out["durationMs"] = _int_in_range(event["durationMs"], 0, 1 << 62, "durationMs")
        if event.get("dryRun") is not None:
            out["dryRun"] = bool(event["dryRun"])
    else:  # error
        _require(isinstance(event.get("message"), str) and event["message"] != "", "error 缺少 message")
        out["message"] = event["message"]
        if event.get("code") is not None:
            out["code"] = str(event["code"])
    return out


def parse_event(line: str) -> Optional[dict]:
    """解析单行 stdout。

    @param line 一行文本
    @return 归一化事件；非 JSON 或非法时返回 None（调用方按纯文本日志处理）
    """
    if not line:
        return None
    s = line.strip()
    if not s.startswith("{"):
        return None
    try:
        obj = json.loads(s)
    except Exception:  # noqa: BLE001 - 非 JSON
        return None
    if not isinstance(obj, dict) or obj.get("type") not in TYPES:
        return None
    try:
        return validate(obj)
    except ValueError:
        return None


def iter_events(lines: Iterable[str]) -> Iterator[dict]:
    """从多行中产出合法事件（忽略纯文本行）。"""
    for line in lines:
        ev = parse_event(line)
        if ev is not None:
            yield ev


def to_task(event: Mapping[str, Any]) -> tuple[str, dict]:
    """事件 → 既有 WS 消息类型与负载（TASK_PROGRESS/TASK_LOG/TASK_RESULT/TASK_ERROR）。"""
    etype = event.get("type")
    if etype == "progress":
        return "TASK_PROGRESS", {
            "phase": event.get("phase"),
            "progress": event.get("progress"),
            "step": event.get("step"),
            "totalSteps": event.get("totalSteps"),
            "metrics": event.get("metrics"),
            "etaSeconds": event.get("etaSeconds"),
        }
    if etype == "log":
        return "TASK_LOG", {
            "level": event.get("level"),
            "message": event.get("message"),
            "seq": event.get("seq"),
        }
    if etype == "result":
        return "TASK_RESULT", {
            "status": event.get("status"),
            "outputUri": event.get("outputUri"),
            "checksum": event.get("checksum"),
            "sizeBytes": event.get("sizeBytes"),
            "metrics": event.get("metrics"),
            "durationMs": event.get("durationMs"),
            "dryRun": event.get("dryRun"),
        }
    code_int = _coerce_code(event.get("code"))
    if code_int is None:
        # 未分类错误：默认 5000，但保守视为不可重试（与历史行为一致，避免重试风暴）
        code_int = DEFAULT_ERROR_CODE
        retryable = False
    else:
        retryable = _retryable(code_int)
    return "TASK_ERROR", {
        "code": code_int,
        "message": event.get("message"),
        "retryable": retryable,
    }


def _retryable(code_int: int) -> bool:
    """按单源错误码枚举判定是否可重试（未知码视为不可重试）。"""
    try:
        from maas_runtime.protocol import ErrorCode  # 延迟导入：发射侧无需 pydantic
    except Exception:  # noqa: BLE001 - 无控制面依赖时降级
        return False
    try:
        return ErrorCode(code_int).retryable
    except ValueError:
        return False


class JobEmitter:
    """作业事件发射器：向 stdout（或指定流）输出 JSON Lines。"""

    def __init__(self, stream: Optional[TextIO] = None, job_id: Optional[str] = None) -> None:
        self._stream = stream if stream is not None else sys.stdout
        self._job_id = job_id if job_id is not None else os.environ.get("MAAS_JOB_ID")

    def progress(self, phase: str, progress: int, **kwargs: Any) -> None:
        self._emit(build_progress(phase, progress, job_id=self._job_id, **kwargs))

    def log(self, level: str, message: str, **kwargs: Any) -> None:
        self._emit(build_log(level, message, job_id=self._job_id, **kwargs))

    def result(self, status: str, **kwargs: Any) -> None:
        self._emit(build_result(status, job_id=self._job_id, **kwargs))

    def error(self, message: str, **kwargs: Any) -> None:
        self._emit(build_error(message, job_id=self._job_id, **kwargs))

    def emit(self, event: Mapping[str, Any]) -> None:
        """直接输出已构造事件（会校验）。"""
        self._emit(validate(event))

    def _emit(self, event: dict) -> None:
        self._stream.write(json.dumps(event, ensure_ascii=False) + "\n")
        self._stream.flush()
