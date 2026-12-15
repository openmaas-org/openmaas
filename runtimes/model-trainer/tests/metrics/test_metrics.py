# AI-MaaS - AI Model as a Service Platform
# Copyright (c) 2026 清如许 <solomonxu@163.com>
# SPDX-License-Identifier: Apache-2.0

"""任务指标库单测（C5）。"""

from __future__ import annotations

from model_trainer.metrics import evaluation as M


def test_accuracy_and_f1() -> None:
    preds = ["a", "b", "a", "b"]
    refs = ["a", "a", "a", "b"]
    assert M.accuracy(preds, refs) == 0.75
    # 宏 F1：类别 a/b 各算再平均（对包含错误分类的样本有区分度）
    assert 0.0 <= M.f1_macro(preds, refs) <= 1.0


def test_exact_match_and_rouge() -> None:
    assert M.exact_match(["x", " y "], ["x", "y"]) == 1.0
    assert M.rouge_l(["a b c"], ["a b c"]) == 1.0
    assert M.rouge_l(["a b"], ["x y"]) == 0.0


def test_wer_cer() -> None:
    assert M.wer(["hello world"], ["hello world"]) == 0.0
    assert M.wer(["hello world"], ["hello"]) == 0.5          # 缺一个词 / 2
    assert M.cer(["abc"], ["abc"]) == 0.0
    assert abs(M.cer(["abc"], ["abd"]) - 1 / 3) < 1e-9       # 1 个字符错 / 3


def test_retrieval_metrics() -> None:
    rankings = [["d1", "d2", "d3"], ["d9", "d8", "d1"]]
    relevant = [{"d2"}, {"d1"}]
    assert M.recall_at_k(rankings, relevant, 3) == 1.0       # 两个都在前3
    assert M.recall_at_k(rankings, relevant, 2) == 0.5       # 仅查询1命中前2
    assert M.recall_at_k(rankings, relevant, 1) == 0.0
    assert abs(M.mrr(rankings, relevant) - (0.5 + 1 / 3) / 2) < 1e-9


def test_compute_metrics_by_task() -> None:
    from model_trainer.training.strategies.eval_task import compute_metrics

    assert compute_metrics("classification", [0, 1], [0, 0])["accuracy"] == 0.5
    asr = compute_metrics("automatic-speech-recognition", ["a b"], ["a b"])
    assert asr["wer"] == 0.0 and asr["cer"] == 0.0
    gen = compute_metrics("text-generation", ["x"], ["x"])
    assert gen["exactMatch"] == 1.0


def test_task_metrics_mapping() -> None:
    assert M.metric_names("classification") == ["accuracy", "f1"]
    assert M.metric_names("automatic-speech-recognition") == ["cer", "wer"]
    assert M.metric_names("unknown") == []
