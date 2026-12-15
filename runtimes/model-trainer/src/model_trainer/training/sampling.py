# AI-MaaS - AI Model as a Service Platform
# Copyright (c) 2026 清如许 <solomonxu@163.com>
# SPDX-License-Identifier: Apache-2.0

"""训练数据采样：按比例/条数，随机或分层，固定种子可复现。

- 仅作用于训练集（验证集不在本模块处理范围）；
- ``stratified`` 依据行内的类别字段（label/category/class/intent/type）按比例分配，
  缺少类别字段时回退随机采样；
- 固定 ``seed`` 时同一数据集两次采样结果一致。
"""

from __future__ import annotations

import random
from dataclasses import dataclass
from typing import Any

_STRATIFY_KEYS = ("label", "category", "class", "intent", "type")


@dataclass
class SamplingConfig:
    """采样配置。"""

    enabled: bool = False
    mode: str = "ratio"          # ratio（按比例）| count（按条数）
    ratio: float = 1.0           # 0 < ratio <= 1
    count: int = 0               # 正整数
    strategy: str = "random"     # random | stratified
    seed: int = 42

    @classmethod
    def from_spec(cls, raw: Any, split: str = "train") -> "SamplingConfig":
        """从 trainSpec.hyperparams.sampling 解析指定 split；兼容嵌套 {train,validation,test}。"""
        if not isinstance(raw, dict):
            return cls()
        if isinstance(raw.get(split), dict):
            raw = raw[split]
        elif split != "train" and isinstance(raw.get("train"), dict):
            return cls()   # 嵌套但该 split 未配置
        elif split == "train" and isinstance(raw.get("train"), dict):
            raw = raw["train"]
        def num(value: Any, default: float) -> float:
            try:
                return float(value)
            except (TypeError, ValueError):
                return default
        return cls(
            enabled=bool(raw.get("enabled")),
            mode=str(raw.get("mode") or "ratio").strip().lower(),
            ratio=num(raw.get("ratio"), 1.0),
            count=int(num(raw.get("count"), 0)),
            strategy=str(raw.get("strategy") or "random").strip().lower(),
            seed=int(num(raw.get("seed"), 42)),
        )


def apply_sampling(rows: list[dict[str, Any]],
                   cfg: SamplingConfig) -> tuple[list[dict[str, Any]], dict[str, Any]]:
    """按配置采样，返回（采样后行, 采样信息）。"""
    total = len(rows)
    if total == 0:
        return rows, _info(cfg, 0, 0)
    if not cfg.enabled:
        return list(rows), _info(cfg, total, total)

    target = _target_count(total, cfg)
    rng = random.Random(cfg.seed)
    if target >= total:
        selected = list(rows)
    elif cfg.strategy == "stratified":
        selected = _stratified(rows, target, rng)
    else:
        selected = _random(rows, target, rng)
    return selected, _info(cfg, total, len(selected))


def _target_count(total: int, cfg: SamplingConfig) -> int:
    if cfg.mode == "count":
        target = cfg.count
    else:
        ratio = min(max(cfg.ratio, 0.0), 1.0)
        target = int(round(total * ratio))
    return max(1, min(target, total))


def _random(rows: list[dict[str, Any]], target: int,
            rng: random.Random) -> list[dict[str, Any]]:
    indices = rng.sample(range(len(rows)), target)
    return [rows[i] for i in indices]


def _stratified(rows: list[dict[str, Any]], target: int,
                rng: random.Random) -> list[dict[str, Any]]:
    key = _stratify_key(rows)
    if key is None:
        return _random(rows, target, rng)
    groups: dict[str, list[int]] = {}
    for idx, row in enumerate(rows):
        groups.setdefault(str(row.get(key)), []).append(idx)
    selected: list[int] = []
    for indices in groups.values():
        quota = max(1, int(round(target * len(indices) / len(rows))))
        quota = min(quota, len(indices))
        selected.extend(rng.sample(indices, quota))
    if len(selected) > target:
        selected = rng.sample(selected, target)
    return [rows[i] for i in selected]


def _stratify_key(rows: list[dict[str, Any]]) -> str | None:
    for key in _STRATIFY_KEYS:
        if any(isinstance(row, dict) and row.get(key) not in (None, "") for row in rows):
            return key
    return None


def _info(cfg: SamplingConfig, total: int, sampled: int) -> dict[str, Any]:
    return {
        "enabled": cfg.enabled,
        "mode": cfg.mode,
        "strategy": cfg.strategy,
        "seed": cfg.seed,
        "totalSamples": total,
        "sampledSamples": sampled,
        "sampleRatio": round(sampled / total, 6) if total else 0.0,
    }


def stream_sample(rows_iter, cfg: "SamplingConfig", max_samples: int = 0):
    """流式采样（不落盘）：边读边采样，返回 (selected_rows, total_seen, early_stopped)。

    - ``count``：蓄水池抽样（精确均匀，需读完流；内存 O(count)）；
    - ``ratio``（random）：按固定种子的伯努利抽样；若给出 ``max_samples`` 上限则达上限即提前停止；
    - 未启用采样：取前 ``max_samples`` 条即停（与既有"采样后截断"口径一致）。
    """
    selected: list[dict[str, Any]] = []
    total = 0
    early = False
    if cfg.enabled and cfg.mode == "count":
        k = max(1, cfg.count)
        rng = random.Random(cfg.seed)
        reservoir: list[dict[str, Any]] = []
        for row in rows_iter:
            total += 1
            if len(reservoir) < k:
                reservoir.append(row)
            else:
                j = rng.randint(1, total)
                if j <= k:
                    reservoir[j - 1] = row
        selected = reservoir
    elif cfg.enabled:
        p = min(max(cfg.ratio, 0.0), 1.0)
        rng = random.Random(cfg.seed)
        cap = max_samples or 0
        for row in rows_iter:
            total += 1
            if rng.random() < p:
                selected.append(row)
            if cap and len(selected) >= cap:
                early = True
                break
    else:
        cap = max_samples or 0
        for row in rows_iter:
            total += 1
            selected.append(row)
            if cap and len(selected) >= cap:
                early = True
                break
    if max_samples and len(selected) > max_samples:
        selected = selected[:max_samples]
    return selected, total, early
