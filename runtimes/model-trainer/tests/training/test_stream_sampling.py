# AI-MaaS - AI Model as a Service Platform
# Copyright (c) 2026 清如许 <solomonxu@163.com>
# SPDX-License-Identifier: Apache-2.0

"""流式采样：不落盘、按需提前停止、语义与既有采样一致。"""

from model_trainer.training.sampling import SamplingConfig, stream_sample


def _rows(n):
    return ({"text": f"row-{i}", "i": i} for i in range(n))


def test_disabled_takes_head_and_stops_early():
    cfg = SamplingConfig(enabled=False)
    sel, seen, early = stream_sample(_rows(1000), cfg, max_samples=10)
    assert len(sel) == 10 and early is True and seen == 10
    assert sel[0]["i"] == 0 and sel[-1]["i"] == 9


def test_count_reservoir_returns_exact_count_and_reads_all():
    cfg = SamplingConfig(enabled=True, mode="count", count=5, seed=7)
    sel, seen, early = stream_sample(_rows(1000), cfg, max_samples=0)
    assert len(sel) == 5 and seen == 1000 and early is False


def test_ratio_bernoulli_respects_cap_and_early_stop():
    cfg = SamplingConfig(enabled=True, mode="ratio", ratio=0.5, seed=1)
    sel, seen, early = stream_sample(_rows(100000), cfg, max_samples=100)
    assert len(sel) == 100 and early is True and seen < 100000


def test_count_never_exceeds_available():
    cfg = SamplingConfig(enabled=True, mode="count", count=50, seed=1)
    sel, seen, early = stream_sample(_rows(10), cfg, max_samples=0)
    assert len(sel) == 10 and seen == 10
