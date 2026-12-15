# AI-MaaS - AI Model as a Service Platform
# Copyright (c) 2026 清如许 <solomonxu@163.com>
# SPDX-License-Identifier: Apache-2.0

"""训练数据采样单测：比例/条数/分层/种子可复现。"""

from __future__ import annotations

from model_trainer.training.sampling import SamplingConfig, apply_sampling


def _rows(n: int, label_cycle: int = 0) -> list[dict]:
    return [{"text": f"t{i}", "label": str(i % label_cycle)} if label_cycle else {"text": f"t{i}"}
            for i in range(n)]


def test_disabled_uses_all() -> None:
    rows = _rows(50)
    out, info = apply_sampling(rows, SamplingConfig(enabled=False))
    assert len(out) == 50
    assert info["totalSamples"] == 50 and info["sampledSamples"] == 50


def test_ratio_sampling() -> None:
    rows = _rows(50000)
    out, info = apply_sampling(rows, SamplingConfig(enabled=True, mode="ratio", ratio=0.1))
    assert len(out) == 5000
    assert info["sampledSamples"] == 5000 and info["sampleRatio"] == 0.1


def test_count_sampling() -> None:
    rows = _rows(1000)
    out, info = apply_sampling(rows, SamplingConfig(enabled=True, mode="count", count=100))
    assert len(out) == 100
    assert info["sampledSamples"] == 100


def test_same_seed_is_reproducible() -> None:
    rows = _rows(1000)
    cfg = SamplingConfig(enabled=True, mode="count", count=100, seed=7)
    a, _ = apply_sampling(rows, cfg)
    b, _ = apply_sampling(rows, cfg)
    assert [r["text"] for r in a] == [r["text"] for r in b]


def test_stratified_keeps_label_distribution() -> None:
    # 3 类各 1000 条，抽 10% 应大致每类 100 条
    rows = []
    for label in ("a", "b", "c"):
        rows += [{"text": f"{label}{i}", "label": label} for i in range(1000)]
    out, info = apply_sampling(
        rows, SamplingConfig(enabled=True, mode="ratio", ratio=0.1, strategy="stratified"))
    counts = {label: sum(1 for r in out if r["label"] == label) for label in ("a", "b", "c")}
    assert info["strategy"] == "stratified"
    assert all(90 <= c <= 110 for c in counts.values()), counts


def test_count_clamped_to_total() -> None:
    rows = _rows(10)
    out, _ = apply_sampling(rows, SamplingConfig(enabled=True, mode="count", count=999))
    assert len(out) == 10
