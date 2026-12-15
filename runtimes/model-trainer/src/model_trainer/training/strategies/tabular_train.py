# AI-MaaS - AI Model as a Service Platform
# Copyright (c) 2026 清如许 <solomonxu@163.com>
# SPDX-License-Identifier: Apache-2.0

"""表格分类/回归策略（MLP + 类别嵌入）。

- 特征：数值列（中位数填充 + 标准化）与类别列（字典编码 + Embedding）拼接；
- 任务：task_type=classification|regression（缺省按标签推断）；
- 产物：model.pt（state_dict+结构）+ encoders.json（列类型/映射/标准化）+ train_meta.json。
"""

from __future__ import annotations

import json
import logging
from pathlib import Path
from typing import Any

from model_trainer.training.control import TrainControl
from model_trainer.metrics.report import MetricsReporter
from model_trainer.training.strategies import control_support
from model_trainer.config.registry import STRATEGY, register
from model_trainer.training.contracts import TrainContext
from model_trainer.training.strategies.hf_peft import HfPeftStrategy
from model_trainer.training.types import TrainArtifact

logger = logging.getLogger(__name__)

_hfp = HfPeftStrategy()

_LABEL_CANDIDATES = ("label", "target", "y", "class", "churn", "price", "score")
_DROP_COLUMNS = {"id", "index", "unnamed: 0"}


def _try_float(value: Any) -> float | None:
    try:
        return float(value)
    except (TypeError, ValueError):
        return None


def infer_label_col(rows: list[dict[str, Any]], override: str | None) -> str:
    """确定标签列：显式指定优先，否则按常见命名，最后取末列。"""
    if override and override in rows[0]:
        return override
    lower = {k.lower(): k for k in rows[0].keys()}
    for cand in _LABEL_CANDIDATES:
        if cand in lower:
            return lower[cand]
    return list(rows[0].keys())[-1]


def split_columns(rows: list[dict[str, Any]], label: str) -> tuple[list[str], list[str]]:
    """划分数值列与类别列（抽样判定：可全部解析为浮点即数值）。"""
    cols = [c for c in rows[0].keys() if c != label and c.lower() not in _DROP_COLUMNS]
    sample = rows[: min(len(rows), 200)]
    numeric, categorical = [], []
    for c in cols:
        vals = [r.get(c) for r in sample if r.get(c) not in (None, "")]
        if vals and all(_try_float(v) is not None for v in vals):
            numeric.append(c)
        else:
            categorical.append(c)
    return numeric, categorical


def infer_task_type(y_raw: list[Any], override: str | None) -> str:
    """推断任务类型：显式优先；否则数值且高基数视为回归。"""
    if override in ("classification", "regression"):
        return override
    floats = [_try_float(v) for v in y_raw]
    uniq = {v for v in y_raw}
    if all(f is not None for f in floats) and len(uniq) > 20:
        return "regression"
    return "classification"


def fit_encoders(rows: list[dict[str, Any]], numeric: list[str], categorical: list[str],
                 label: str, task_type: str) -> dict[str, Any]:
    """拟合编码器（仅训练集）：数值均值/标准差/中位数、类别词表、标签映射。"""
    enc: dict[str, Any] = {"label_col": label, "task_type": task_type,
                           "numeric": {}, "categorical": {}, "label_map": {}}
    for c in numeric:
        vals = [_try_float(r.get(c)) for r in rows]
        nums = [v for v in vals if v is not None]
        mean = sum(nums) / len(nums) if nums else 0.0
        std = (sum((v - mean) ** 2 for v in nums) / len(nums)) ** 0.5 if nums else 1.0
        sorted_nums = sorted(nums)
        median = sorted_nums[len(sorted_nums) // 2] if sorted_nums else 0.0
        enc["numeric"][c] = {"mean": mean, "std": std or 1.0, "median": median}
    for c in categorical:
        vocab: dict[str, int] = {}
        for r in rows:
            v = str(r.get(c))
            if v not in vocab:
                vocab[v] = len(vocab) + 1     # 0 保留给未知/缺失
        enc["categorical"][c] = {"vocab": vocab, "cardinality": len(vocab) + 1}
    if task_type == "classification":
        classes = sorted({str(r.get(label)) for r in rows})
        enc["label_map"] = {c: i for i, c in enumerate(classes)}
    return enc


def encode_rows(rows: list[dict[str, Any]], enc: dict[str, Any]) -> tuple[list[list[float]], list[float]]:
    """按编码器把行转为数值特征向量与标签（回归为浮点，分类为类别索引）。"""
    label = enc["label_col"]
    x_rows, y_rows = [], []
    cat_cols = list(enc["categorical"].keys())
    for r in rows:
        feats: list[float] = []
        for c in cat_cols:
            vocab = enc["categorical"][c]["vocab"]
            feats.append(float(vocab.get(str(r.get(c)), 0)))     # 类别索引在前（供 Embedding）
        for c, s in enc["numeric"].items():
            v = _try_float(r.get(c))
            v = s["median"] if v is None else v
            feats.append((v - s["mean"]) / s["std"])
        x_rows.append(feats)
        raw = r.get(label)
        if enc["task_type"] == "classification":
            y_rows.append(float(enc["label_map"].get(str(raw), 0)))
        else:
            y_rows.append(_try_float(raw) or 0.0)
    return x_rows, y_rows


def classification_metrics(pred: list[int], gold: list[int]) -> dict[str, float]:
    """分类指标：准确率 + macro-F1。"""
    n = max(1, len(gold))
    acc = sum(1 for p, g in zip(pred, gold) if p == g) / n
    labels = sorted(set(gold) | set(pred))
    f1s = []
    for lb in labels:
        tp = sum(1 for p, g in zip(pred, gold) if p == lb and g == lb)
        fp = sum(1 for p, g in zip(pred, gold) if p == lb and g != lb)
        fn = sum(1 for p, g in zip(pred, gold) if p != lb and g == lb)
        prec = tp / (tp + fp) if tp + fp else 0.0
        rec = tp / (tp + fn) if tp + fn else 0.0
        f1s.append(2 * prec * rec / (prec + rec) if prec + rec else 0.0)
    return {"accuracy": acc, "f1_macro": sum(f1s) / len(f1s) if f1s else 0.0}


def regression_metrics(pred: list[float], gold: list[float]) -> dict[str, float]:
    """回归指标：RMSE + MAE。"""
    n = max(1, len(gold))
    mse = sum((p - g) ** 2 for p, g in zip(pred, gold)) / n
    mae = sum(abs(p - g) for p, g in zip(pred, gold)) / n
    return {"rmse": mse ** 0.5, "mae": mae}


@register(STRATEGY, "tabular-train")
class TabularTrainStrategy:
    """表格 MLP 训练（name="tabular-train"）。"""

    name = "tabular-train"

    def train(self, ctx: TrainContext) -> TrainArtifact:
        import numpy as np  # noqa: PLC0415
        import torch  # noqa: PLC0415
        from torch import nn  # noqa: PLC0415

        _hfp._report(ctx, "prepare-data", 2)
        hyper = getattr(ctx.spec, "hyperparams", None) or {}
        rows = ctx.records
        label = infer_label_col(rows, str(hyper.get("label_col") or "") or None)
        numeric, categorical = split_columns(rows, label)
        y_raw = [r.get(label) for r in rows]
        task_type = infer_task_type(y_raw, str(hyper.get("task_type") or "") or None)
        ctx.log(f"[TAB] start rows={len(rows)} label={label} task={task_type} "
                f"numeric={len(numeric)} categorical={len(categorical)}")

        split = int(len(rows) * (1 - float(hyper.get("val_ratio", 0.2) or 0.2)))
        train_rows, val_rows = rows[:split] or rows, rows[split:]
        enc = fit_encoders(train_rows, numeric, categorical, label, task_type)
        enc["_hidden"] = int(hyper.get("hidden_size", 256) or 256)
        enc["_layers"] = int(hyper.get("num_layers", 2) or 2)
        enc["_dropout"] = float(hyper.get("dropout", 0.1) or 0.1)
        x_tr, y_tr = encode_rows(train_rows, enc)
        x_va, y_va = encode_rows(val_rows, enc) if val_rows else ([], [])
        _hfp._report(ctx, "tokenize", 8)

        model = self._build_model(torch, nn, enc, categorical)
        device = ctx.config.device
        model.to(device)
        resume = getattr(ctx, "resume_dir", None)
        ckpt_path = Path(resume) / "model.pt" if resume else None
        if ckpt_path is not None and ckpt_path.exists():
            state = torch.load(ckpt_path, map_location=device)
            model.load_state_dict(state.get("state_dict", state), strict=False)
            ctx.log(f"从检查点恢复训练：{ckpt_path}")
        out_dim = len(enc["label_map"]) if task_type == "classification" else 1
        criterion = nn.CrossEntropyLoss() if task_type == "classification" else nn.MSELoss()
        opt = torch.optim.AdamW(model.parameters(), lr=float(ctx.config.lr))
        state = control_support.load_state_for_ctx(ctx, optimizer=opt)
        xt = torch.tensor(np.asarray(x_tr, dtype="float32"), device=device)
        yt = (torch.tensor(np.asarray(y_tr, dtype="int64"), device=device)
              if task_type == "classification"
              else torch.tensor(np.asarray(y_tr, dtype="float32"), device=device))
        batch = max(1, int(ctx.config.per_device_batch_size))
        epochs = max(1, int(ctx.config.epochs))
        ctl = TrainControl.from_ctx(ctx, log=ctx.log)
        self._train_loop(ctx, torch, model, opt, criterion, xt, yt, out_dim, batch, epochs,
                         ctl, enc, int(state.step or 0))
        _hfp._report(ctx, "save", 85)

        metrics = {"rows": len(rows), "task": task_type}
        if x_va:
            metrics.update(self._evaluate(torch, model, enc, x_va, y_va, task_type, device))
        if not ctx.main_process:
            _hfp._report(ctx, "cleanup", 99)
            return TrainArtifact(uri="", checksum="", size_bytes=0, files=[], metrics={})

        artifact = self._save(ctx, torch, model, enc)
        artifact.metrics.update(metrics)
        ctx.log(f"[TAB] done rows={len(rows)} task={task_type} metrics={metrics}")
        return artifact

    def _build_model(self, torch: Any, nn: Any, enc: dict[str, Any], categorical: list[str]) -> Any:
        """构建 MLP：类别 Embedding + 数值向量拼接 → 隐藏层 → 输出头。"""
        hidden = int(enc.get("_hidden", 256))
        layers = int(enc.get("_layers", 2))
        dropout = float(enc.get("_dropout", 0.1))
        cards = [enc["categorical"][c]["cardinality"] for c in categorical]
        emb_dims = [min(16, (card + 1) // 2) for card in cards]
        num_dim = len(enc["numeric"])
        out_dim = len(enc["label_map"]) if enc["task_type"] == "classification" else 1
        enc["_arch"] = {"cards": cards, "emb_dims": emb_dims, "num_dim": num_dim, "out_dim": out_dim,
                        "hidden": hidden, "layers": layers, "dropout": dropout}

        class _Net(nn.Module):  # noqa: D401
            def __init__(self) -> None:
                super().__init__()
                self.embs = nn.ModuleList([nn.Embedding(card, dim) for card, dim in zip(cards, emb_dims)])
                in_dim = sum(emb_dims) + num_dim
                blocks: list[Any] = []
                last = in_dim
                for _ in range(layers):
                    blocks += [nn.Linear(last, hidden), nn.ReLU(), nn.Dropout(dropout)]
                    last = hidden
                blocks.append(nn.Linear(last, out_dim))
                self.mlp = nn.Sequential(*blocks)

            def forward(self, x: Any) -> Any:
                idx = x[:, : len(cards)].long()
                parts = [emb(idx[:, i]) for i, emb in enumerate(self.embs)]
                parts.append(x[:, len(cards):])
                return self.mlp(torch.cat(parts, dim=1))

        return _Net()

    def _train_loop(self, ctx: TrainContext, torch: Any, model: Any, opt: Any, criterion: Any,
                    xt: Any, yt: Any, out_dim: int, batch: int, epochs: int,
                    ctl: TrainControl, enc: dict[str, Any], start_step: int = 0) -> None:
        n = xt.shape[0]
        step, stopped = 0, False
        total_steps = max(1, ((n + batch - 1) // batch) * epochs)
        reporter = MetricsReporter(getattr(ctx, "progress", None), base=15, span=65)

        def writer(ckpt_dir: Path) -> None:
            def save_model(d: Path) -> None:
                torch.save({"state_dict": model.state_dict(), "encoders": enc},
                           str(d / "model.pt"))
            control_support.save_state_for_ctx(
                ctx, ckpt_dir, optimizer=opt, step=step, epoch=epoch + 1,
                strategy=self.name, model_save=save_model)

        for epoch in range(epochs):
            model.train()
            perm = torch.randperm(n, device=xt.device)
            total, steps = 0.0, 0
            for i in range(0, n, batch):
                if step < start_step:
                    step += 1
                    continue
                idx = perm[i:i + batch]
                opt.zero_grad(set_to_none=True)
                out = model(xt[idx])
                loss = criterion(out, yt[idx])
                loss.backward()
                opt.step()
                total += float(loss.detach().cpu())
                steps += 1
                step += 1
                reporter.report(step, total_steps, {"loss": float(loss.detach()), "epoch": epoch + 1})
                directives = ctl.tick(step=step, epoch=epoch + 1, optimizer=opt)
                if directives.save:
                    ctl.save(writer, step=step, epoch=epoch + 1, reason=directives.reason)
                if directives.stop:
                    stopped = True
                    break
            reporter.report(step, total_steps, {
                "loss": round(total / max(1, steps), 6), "epoch": epoch + 1}, force=True)
            if stopped:
                break
        reporter.flush()

    def _evaluate(self, torch: Any, model: Any, enc: dict[str, Any], x_va: Any, y_va: list[Any],
                  task_type: str, device: str) -> dict[str, float]:
        import numpy as np  # noqa: PLC0415

        model.eval()
        with torch.no_grad():
            xt = torch.tensor(np.asarray(x_va, dtype="float32"), device=device)
            out = model(xt)
        if task_type == "classification":
            pred = out.argmax(dim=1).cpu().tolist()
            gold = [int(v) for v in y_va]
            return classification_metrics(pred, gold)
        pred = out.squeeze(1).cpu().tolist()
        return regression_metrics(pred, [float(v) for v in y_va])

    def _save(self, ctx: TrainContext, torch: Any, model: Any, enc: dict[str, Any]) -> TrainArtifact:
        """保存 model.pt + encoders.json + train_meta.json 并上传。"""
        arch = enc.pop("_arch", {})
        enc.update(arch)
        out_dir = ctx.work / "adapter"
        out_dir.mkdir(parents=True, exist_ok=True)
        torch.save({"state_dict": model.state_dict(), "encoders": enc}, str(out_dir / "model.pt"))
        (out_dir / "encoders.json").write_text(json.dumps(enc, ensure_ascii=False), encoding="utf-8")
        (out_dir / "train_meta.json").write_text(
            json.dumps({"strategy": self.name, "task": enc["task_type"]}, ensure_ascii=False),
            encoding="utf-8")
        files = sorted(p.relative_to(out_dir).as_posix() for p in out_dir.rglob("*") if p.is_file())
        _hfp._report(ctx, "upload", 92)
        artifact = _hfp._upload(ctx, out_dir, files)
        artifact.metrics.update({"modality": "tabular", "task": enc["task_type"]})
        return artifact


register(STRATEGY, "tabular-train")(TabularTrainStrategy())
