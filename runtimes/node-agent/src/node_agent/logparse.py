"""作业日志行解析：stdout JSON Lines → 结构化事件；否则视为纯文本日志。

基于公共 SDK ``maas_runtime.job_events``；供 node-agent 采集作业容器标准输出时使用。
"""

from __future__ import annotations

from maas_runtime.job_events import iter_events, parse_event, to_task

__all__ = ["classify", "parse_event", "iter_events", "to_task"]


def classify(line: str) -> tuple[str, object]:
    """分类单行日志。

    @param line 一行文本
    @return ("event", 事件 dict) 或 ("log", 纯文本)
    """
    event = parse_event(line)
    if event is None:
        return ("log", line.rstrip("\n"))
    return ("event", event)
