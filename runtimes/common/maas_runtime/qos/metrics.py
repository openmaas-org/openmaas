"""GPU QoS 观测指标：demand、让出与准入超时。"""

from __future__ import annotations

from prometheus_client import Counter, Gauge

DEMAND_ACTIVE = Gauge(
    "maas_gpu_qos_demand_active", "当前 active 的 GPU QoS demand", ["qos_class"])
DEMAND_OLDEST_AGE = Gauge(
    "maas_gpu_qos_demand_age_seconds", "当前最老 GPU QoS demand 年龄", ["qos_class"])
YIELD_TOTAL = Counter(
    "maas_gpu_qos_yield_total", "批次任务安全点让出次数", ["runtime"])
YIELD_SECONDS = Counter(
    "maas_gpu_qos_yield_seconds", "批次任务累计让出时间", ["runtime"])
ADMISSION_TIMEOUT = Counter(
    "maas_gpu_qos_admission_timeout_total", "BATCH 准入等待超时次数", ["runtime"])


def observe_state(qos_class: str, active: bool, oldest_age_ms: int = 0) -> None:
    """记录一次 demand 查询结果。"""
    label = qos_class.upper()
    DEMAND_ACTIVE.labels(label).set(1 if active else 0)
    DEMAND_OLDEST_AGE.labels(label).set(max(0, int(oldest_age_ms)) / 1000.0)


def observe_yield(runtime: str, seconds: float) -> None:
    """记录一次让出及耗时。"""
    YIELD_TOTAL.labels(runtime).inc()
    YIELD_SECONDS.labels(runtime).inc(max(0.0, float(seconds)))


def observe_admission_timeout(runtime: str) -> None:
    """记录一次 BATCH 准入等待超时。"""
    ADMISSION_TIMEOUT.labels(runtime).inc()
