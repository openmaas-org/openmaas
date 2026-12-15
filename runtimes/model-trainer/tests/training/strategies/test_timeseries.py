# AI-MaaS - AI Model as a Service Platform
# Copyright (c) 2026 清如许 <solomonxu@163.com>
# SPDX-License-Identifier: Apache-2.0

"""时序策略单测：列识别、分组排序、窗口切分、指标、配方绑定。"""

from __future__ import annotations

from model_trainer.config.recipes import resolve
from model_trainer.training.strategies.patchtst_train import (
    build_windows,
    detect_columns,
    forecast_metrics,
    group_series,
)

_ROWS = [
    {"id": "a", "time": "1", "value": "1.0"},
    {"id": "a", "time": "2", "value": "2.0"},
    {"id": "a", "time": "3", "value": "3.0"},
    {"id": "b", "time": "1", "value": "9.0"},
    {"id": "b", "time": "2", "value": "8.0"},
]


def test_detect_columns() -> None:
    id_col, time_col, targets = detect_columns(_ROWS, {})
    assert id_col == "id"
    assert time_col == "time"
    assert targets == ["value"]


def test_detect_columns_override() -> None:
    id_col, time_col, targets = detect_columns(_ROWS, {"id_col": "id", "target_cols": "value"})
    assert id_col == "id"
    assert targets == ["value"]


def test_group_and_windows() -> None:
    groups = group_series(_ROWS, "id", "time")
    assert set(groups) == {"a", "b"}
    xs, ys = build_windows(groups, ["value"], context=2, horizon=1, stride=1)
    assert len(xs) == 1 and len(ys) == 1          # 仅组 a 长度足够（组 b 仅 2 点）
    assert xs[0] == [[1.0, 2.0]]
    assert ys[0] == [[3.0]]


def test_insufficient_window() -> None:
    xs, ys = build_windows(group_series(_ROWS, "id", "time"), ["value"], context=10, horizon=5, stride=1)
    assert xs == [] and ys == []


def test_metrics() -> None:
    m = forecast_metrics([1.0, 2.0], [1.0, 4.0])
    assert m["mae"] == 1.0 and m["mse"] > 0 and 0 <= m["smape"] <= 2


def test_binding() -> None:
    b = resolve("timeseries-forecast")
    assert (b.model_loader, b.dataset_loader, b.strategy) == ("timeseries", "timeseries", "patchtst")
