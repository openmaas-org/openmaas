"""看门狗心跳单测：间隔/抖动、时钟快照、异常不冒泡、可禁用。"""

from __future__ import annotations

import time

from maas_runtime.job_events import JobEmitter

from maas_runtime.watchdog import ActivityClock, start_watchdog


class _Recorder:
    """收集发射事件的假 emitter。"""

    def __init__(self) -> None:
        self.events: list[tuple[str, str]] = []

    def log(self, level: str, message: str, **_: object) -> None:
        self.events.append((level, message))


def test_activity_clock_touch_and_snapshot() -> None:
    clock = ActivityClock()
    phase, since = clock.snapshot()
    assert phase == "startup"
    assert since >= 0
    clock.touch("training")
    phase2, since2 = clock.snapshot()
    assert phase2 == "training"
    assert since2 <= since + 0.01


def test_watchdog_emits_heartbeat() -> None:
    rec = _Recorder()
    clock = ActivityClock()
    stop = start_watchdog(rec, clock, interval=0.05, jitter=0.0)  # type: ignore[arg-type]
    assert stop is not None
    time.sleep(0.2)
    stop.set()
    assert rec.events, "看门狗应至少补发一次心跳"
    assert all(level == "DEBUG" and "watchdog alive" in msg for level, msg in rec.events)


def test_watchdog_disabled_when_interval_non_positive() -> None:
    rec = _Recorder()
    stop = start_watchdog(rec, ActivityClock(), interval=0, jitter=0.0)  # type: ignore[arg-type]
    assert stop is None
    time.sleep(0.05)
    assert rec.events == []


def test_watchdog_exception_does_not_escape() -> None:
    class _Boom:
        def log(self, *_: object, **__: object) -> None:
            raise RuntimeError("boom")

    stop = start_watchdog(_Boom(), ActivityClock(), interval=0.02, jitter=0.0)  # type: ignore[arg-type]
    assert stop is not None
    time.sleep(0.1)
    stop.set()  # 异常被吞掉，主流程不受影响


def test_watchdog_uses_real_emitter() -> None:
    import io

    buf = io.StringIO()
    emitter = JobEmitter(stream=buf, job_id="1")
    stop = start_watchdog(emitter, ActivityClock(), interval=0.05, jitter=0.0)
    assert stop is not None
    time.sleep(0.15)
    stop.set()
    assert "watchdog alive" in buf.getvalue()
