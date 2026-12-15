# AI-MaaS - AI Model as a Service Platform
# Copyright (c) 2026 清如许 <solomonxu@163.com>
# SPDX-License-Identifier: Apache-2.0

"""表格策略单测：标签推断、列划分、编码器、指标、配方绑定。"""

from __future__ import annotations

from model_trainer.config.recipes import resolve
from model_trainer.training.strategies.tabular_train import (
    classification_metrics,
    encode_rows,
    fit_encoders,
    infer_label_col,
    infer_task_type,
    regression_metrics,
    split_columns,
)

_ROWS = [
    {"age": "25", "city": "bj", "score": "0.5", "label": "1"},
    {"age": "40", "city": "sh", "score": "0.9", "label": "0"},
    {"age": "35", "city": "bj", "score": "0.3", "label": "1"},
]


def test_infer_label_col() -> None:
    assert infer_label_col(_ROWS, None) == "label"
    assert infer_label_col(_ROWS, "city") == "city"
    rows2 = [{"a": "1", "b": "2"}]
    assert infer_label_col(rows2, None) == "b"


def test_split_columns() -> None:
    numeric, categorical = split_columns(_ROWS, "label")
    assert numeric == ["age", "score"]
    assert categorical == ["city"]


def test_infer_task_type() -> None:
    assert infer_task_type(["1", "0"], None) == "classification"
    assert infer_task_type([str(i) for i in range(50)], None) == "regression"
    assert infer_task_type(["a", "b"], "regression") == "regression"


def test_fit_and_encode() -> None:
    numeric, categorical = split_columns(_ROWS, "label")
    enc = fit_encoders(_ROWS, numeric, categorical, "label", "classification")
    assert set(enc["label_map"]) == {"0", "1"}
    assert enc["categorical"]["city"]["cardinality"] >= 2
    x, y = encode_rows(_ROWS, enc)
    assert len(x) == 3 and len(x[0]) == 3        # 1 类别 + 2 数值
    assert all(isinstance(v, float) for v in y)


def test_metrics() -> None:
    assert classification_metrics([1, 0], [1, 1])["accuracy"] == 0.5
    r = regression_metrics([1.0, 2.0], [1.0, 4.0])
    assert r["mae"] == 1.0 and r["rmse"] > 0


def test_binding() -> None:
    b = resolve("tabular-train")
    assert (b.model_loader, b.dataset_loader, b.strategy) == ("tabular", "tabular", "tabular-train")
