# AI-MaaS - AI Model as a Service Platform
# Copyright (c) 2026 清如许 <solomonxu@163.com>
# SPDX-License-Identifier: Apache-2.0

"""任务指标库（C5）：纯 Python 实现常用指标，按任务类型聚合。

- 分类：accuracy、macro-F1
- 序列生成：exact-match、ROUGE-L(F)
- 语音识别：WER、CER
- 检索/重排：Recall@k、MRR

重指标（BERTScore/FID/mAP）依赖较重，后续可选接入。
"""

from __future__ import annotations

from typing import Any, Callable, Sequence


def accuracy(preds: Sequence[Any], refs: Sequence[Any]) -> float:
    """准确率。"""
    n = min(len(preds), len(refs))
    if n == 0:
        return 0.0
    return sum(1 for i in range(n) if preds[i] == refs[i]) / n


def f1_macro(preds: Sequence[Any], refs: Sequence[Any], labels: Sequence[Any] | None = None) -> float:
    """宏平均 F1（多分类）。"""
    labels = list(labels) if labels is not None else sorted(set(list(preds) + list(refs)), key=str)
    if not labels:
        return 0.0
    scores = []
    for label in labels:
        tp = sum(1 for p, r in zip(preds, refs) if p == label and r == label)
        fp = sum(1 for p, r in zip(preds, refs) if p == label and r != label)
        fn = sum(1 for p, r in zip(preds, refs) if p != label and r == label)
        precision = tp / (tp + fp) if (tp + fp) else 0.0
        recall = tp / (tp + fn) if (tp + fn) else 0.0
        scores.append(2 * precision * recall / (precision + recall) if (precision + recall) else 0.0)
    return sum(scores) / len(scores)


def exact_match(preds: Sequence[str], refs: Sequence[str]) -> float:
    """字符串完全匹配率（忽略首尾空白）。"""
    n = min(len(preds), len(refs))
    if n == 0:
        return 0.0
    return sum(1 for i in range(n) if str(preds[i]).strip() == str(refs[i]).strip()) / n


def _lcs_len(a: Sequence[Any], b: Sequence[Any]) -> int:
    """最长公共子序列长度（O(len(a)*len(b))）。"""
    if not a or not b:
        return 0
    prev = [0] * (len(b) + 1)
    for x in a:
        cur = [0] * (len(b) + 1)
        for j, y in enumerate(b, 1):
            cur[j] = prev[j - 1] + 1 if x == y else max(prev[j], cur[j - 1])
        prev = cur
    return prev[-1]


def rouge_l(preds: Sequence[str], refs: Sequence[str]) -> float:
    """ROUGE-L F1（基于最长公共子序列，空格分词）。"""
    if not preds or not refs:
        return 0.0
    total = 0.0
    n = min(len(preds), len(refs))
    for i in range(n):
        p, r = str(preds[i]).split(), str(refs[i]).split()
        lcs = _lcs_len(p, r)
        if lcs == 0:
            continue
        precision, recall = lcs / len(p), lcs / len(r)
        total += 2 * precision * recall / (precision + recall) if (precision + recall) else 0.0
    return total / n if n else 0.0


def _edit_distance(a: Sequence[Any], b: Sequence[Any]) -> int:
    """Levenshtein 距离。"""
    if not a:
        return len(b)
    if not b:
        return len(a)
    prev = list(range(len(b) + 1))
    for i, x in enumerate(a, 1):
        cur = [i] + [0] * len(b)
        for j, y in enumerate(b, 1):
            cur[j] = min(prev[j] + 1, cur[j - 1] + 1, prev[j - 1] + (0 if x == y else 1))
        prev = cur
    return prev[-1]


def wer(refs: Sequence[str], hyps: Sequence[str]) -> float:
    """词错误率 WER（空格分词；按参考总词数归一）。"""
    n = min(len(refs), len(hyps))
    if n == 0:
        return 0.0
    dist = sum(_edit_distance(str(refs[i]).split(), str(hyps[i]).split()) for i in range(n))
    denom = sum(len(str(refs[i]).split()) for i in range(n))
    return dist / denom if denom else 0.0


def cer(refs: Sequence[str], hyps: Sequence[str]) -> float:
    """字符错误率 CER（按参考总字符数归一）。"""
    n = min(len(refs), len(hyps))
    if n == 0:
        return 0.0
    dist = sum(_edit_distance(list(str(refs[i])), list(str(hyps[i]))) for i in range(n))
    denom = sum(len(str(refs[i])) for i in range(n))
    return dist / denom if denom else 0.0


def recall_at_k(rankings: Sequence[Sequence[Any]], relevant: Sequence[set], k: int) -> float:
    """Recall@k：命中前 k 的查询占比。"""
    n = min(len(rankings), len(relevant))
    if n == 0 or k <= 0:
        return 0.0
    hits = sum(1 for i in range(n) if set(list(rankings[i])[:k]) & relevant[i])
    return hits / n


def mrr(rankings: Sequence[Sequence[Any]], relevant: Sequence[set]) -> float:
    """MRR：首个命中名次的倒数均值。"""
    n = min(len(rankings), len(relevant))
    if n == 0:
        return 0.0
    total = 0.0
    for i in range(n):
        for rank, item in enumerate(rankings[i], 1):
            if item in relevant[i]:
                total += 1.0 / rank
                break
    return total / n


# 任务类型 → 指标集合（键为指标名，供 metrics 事件/产物使用）
TASK_METRICS: dict[str, dict[str, Callable[..., float]]] = {
    "classification": {"accuracy": accuracy, "f1": f1_macro},
    "text-generation": {"exactMatch": exact_match, "rougeL": rouge_l},
    "automatic-speech-recognition": {"wer": wer, "cer": cer},
    "retrieval": {"recall@k": recall_at_k, "mrr": mrr},
}


def metric_names(task_type: str | None) -> list[str]:
    """任务类型对应的指标名列表。"""
    return sorted(TASK_METRICS.get(task_type or "", {}).keys())
