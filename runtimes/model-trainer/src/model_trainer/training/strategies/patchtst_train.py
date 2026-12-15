# AI-MaaS - AI Model as a Service Platform
# Copyright (c) 2026 清如许 <solomonxu@163.com>
# SPDX-License-Identifier: Apache-2.0

"""PatchTST 时序预测策略（自实现，通道独立 + RevIN）。

- 输入：长表（可选 id/time 列 + 数值通道）；按 context_length 滑窗预测 prediction_length；
- 模型：patch 切分 → 线性嵌入 + 位置编码 → TransformerEncoder → flatten 预测头；
- 归一化：RevIN（按窗口实例标准化，预测后反归一化）；
- 产物：model.pt + encoders.json + train_meta.json；指标 MSE/MAE/sMAPE。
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

_ID_CANDIDATES = ("id", "series", "series_id", "item", "entity")
_TIME_CANDIDATES = ("time", "timestamp", "date", "ds", "datetime")
_TARGET_CANDIDATES = ("value", "target", "y", "sales", "close", "demand")


def _try_float(value: Any) -> float | None:
    try:
        return float(value)
    except (TypeError, ValueError):
        return None


def detect_columns(rows: list[dict[str, Any]], hyper: dict[str, Any]) -> tuple[str | None, str | None, list[str]]:
    """确定 (id 列, time 列, 目标通道列)；显式超参优先，否则按命名启发式。"""
    cols = list(rows[0].keys())
    lower = {c.lower(): c for c in cols}
    id_col = hyper.get("id_col") or next((lower[c] for c in _ID_CANDIDATES if c in lower), None)
    time_col = hyper.get("time_col") or next((lower[c] for c in _TIME_CANDIDATES if c in lower), None)
    targets = hyper.get("target_cols")
    if isinstance(targets, str):
        targets = [t.strip() for t in targets.split(",") if t.strip()]
    if not targets:
        named = [lower[c] for c in _TARGET_CANDIDATES if c in lower]
        if named:
            targets = [named[0]]
        else:
            numeric = [c for c in cols if c not in (id_col, time_col)
                       and all(_try_float(r.get(c)) is not None for r in rows[:50] if r.get(c) not in (None, ""))]
            targets = numeric[-1:] or []
    return id_col, time_col, list(targets)


def group_series(rows: list[dict[str, Any]], id_col: str | None,
                 time_col: str | None) -> dict[str, list[dict[str, Any]]]:
    """按序列分组并按时间排序（time 列可解析时）。"""
    groups: dict[str, list[dict[str, Any]]] = {}
    for r in rows:
        key = str(r.get(id_col)) if id_col else "__all__"
        groups.setdefault(key, []).append(r)
    for key, items in groups.items():
        if time_col:
            items.sort(key=lambda r: _try_float(r.get(time_col)) if _try_float(r.get(time_col)) is not None
                       else str(r.get(time_col) or ""))
    return groups


def build_windows(groups: dict[str, list[dict[str, Any]]], targets: list[str], context: int,
                  horizon: int, stride: int) -> tuple[list[list[list[float]]], list[list[list[float]]]]:
    """滑窗切分：返回 X[B,C,context]、Y[B,C,horizon] 的 Python 列表（C=目标通道数）。"""
    xs: list[list[list[float]]] = []
    ys: list[list[list[float]]] = []
    span = context + horizon
    for items in groups.values():
        series = [[_try_float(r.get(c)) for r in items] for c in targets]
        if not series or any(all(v is None for v in ch) for ch in series):
            continue
        length = len(items)
        for start in range(0, length - span + 1, max(1, stride)):
            x = [[0.0 if ch[i] is None else float(ch[i]) for i in range(start, start + context)]
                 for ch in series]
            y = [[0.0 if ch[i] is None else float(ch[i]) for i in range(start + context, start + span)]
                 for ch in series]
            xs.append(x)
            ys.append(y)
    return xs, ys


def forecast_metrics(pred: list[float], gold: list[float]) -> dict[str, float]:
    """预测指标：MSE/MAE/sMAPE（sMAPE 分母保护）。"""
    n = max(1, len(gold))
    mse = sum((p - g) ** 2 for p, g in zip(pred, gold)) / n
    mae = sum(abs(p - g) for p, g in zip(pred, gold)) / n
    smape = sum(2 * abs(p - g) / (abs(p) + abs(g) + 1e-8) for p, g in zip(pred, gold)) / n
    return {"mse": mse, "mae": mae, "smape": smape}


@register(STRATEGY, "patchtst")
class PatchTSTStrategy:
    """PatchTST 时序预测（name="patchtst"）。"""

    name = "patchtst"

    def train(self, ctx: TrainContext) -> TrainArtifact:
        import numpy as np  # noqa: PLC0415
        import torch  # noqa: PLC0415
        from torch import nn  # noqa: PLC0415

        _hfp._report(ctx, "prepare-data", 2)
        hyper = dict(getattr(ctx.spec, "hyperparams", None) or {})
        rows = ctx.records
        id_col, time_col, targets = detect_columns(rows, hyper)
        if not targets:
            raise ValueError("未识别到目标数值通道（请指定 target_cols 或提供 value/target 列）")
        context = int(hyper.get("context_length", 256) or 256)
        horizon = int(hyper.get("prediction_length", 24) or 24)
        patch = min(int(hyper.get("patch_length", 16) or 16), context)
        stride = int(hyper.get("stride", 8) or 8)
        groups = group_series(rows, id_col, time_col)
        xs, ys = build_windows(groups, targets, context, horizon, stride)
        if not xs:
            raise ValueError(f"窗口不足：需序列长度≥{context + horizon}（当前序列={len(rows)} 行）")
        ctx.log(f"[TS] start rows={len(rows)} series={len(groups)} channels={len(targets)} "
                f"windows={len(xs)} context={context} horizon={horizon}")

        xt = torch.tensor(np.asarray(xs, dtype="float32"))
        yt = torch.tensor(np.asarray(ys, dtype="float32"))
        n = xt.shape[0]
        val = max(1, int(n * float(hyper.get("val_ratio", 0.2) or 0.2)))
        idx = torch.randperm(n)
        val_idx = idx[:val]
        tr_idx = idx[val:] if n > val else idx
        model = self._build_model(torch, nn, len(targets), context, horizon, patch, stride,
                                  int(hyper.get("d_model", 128) or 128),
                                  int(hyper.get("n_heads", 8) or 8),
                                  int(hyper.get("n_layers", 3) or 3),
                                  float(hyper.get("dropout", 0.1) or 0.1))
        device = ctx.config.device
        model.to(device)
        resume = getattr(ctx, "resume_dir", None)
        ckpt_path = Path(resume) / "model.pt" if resume else None
        if ckpt_path is not None and ckpt_path.exists():
            state = torch.load(ckpt_path, map_location=device)
            model.load_state_dict(state.get("state_dict", state), strict=False)
            ctx.log(f"从检查点恢复训练：{ckpt_path}")
        opt = torch.optim.AdamW(model.parameters(), lr=float(ctx.config.lr))
        state = control_support.load_state_for_ctx(ctx, optimizer=opt)
        ctl = TrainControl.from_ctx(ctx, log=ctx.log)
        self._train_loop(ctx, torch, nn, model, opt, xt[tr_idx].to(device), yt[tr_idx].to(device),
                         max(1, int(ctx.config.per_device_batch_size)),
                         max(1, int(ctx.config.epochs)), ctl, int(state.step or 0))
        _hfp._report(ctx, "save", 88)
        metrics = {"rows": len(rows), "series": len(groups), "windows": n, "channels": len(targets)}
        metrics.update(self._evaluate(torch, model, xt[val_idx].to(device), yt[val_idx].to(device)))
        if not ctx.main_process:
            _hfp._report(ctx, "cleanup", 99)
            return TrainArtifact(uri="", checksum="", size_bytes=0, files=[], metrics={})
        artifact = self._save(ctx, torch, model, context, horizon, patch, stride, targets, id_col, time_col)
        artifact.metrics.update(metrics)
        ctx.log(f"[TS] done windows={n} metrics={metrics}")
        return artifact

    def _build_model(self, torch: Any, nn: Any, channels: int, context: int, horizon: int,
                     patch: int, stride: int, d_model: int, n_heads: int, n_layers: int,
                     dropout: float) -> Any:
        """构建 PatchTST（通道独立 + RevIN）。"""
        num_patches = (context - patch) // stride + 1

        class _PatchTST(nn.Module):  # noqa: D401
            def __init__(self) -> None:
                super().__init__()
                self.patch, self.stride, self.num_patches = patch, stride, num_patches
                self.embed = nn.Linear(patch, d_model)
                self.pos = nn.Parameter(torch.zeros(1, num_patches, d_model))
                nn.init.normal_(self.pos, std=0.02)
                layer = nn.TransformerEncoderLayer(d_model, n_heads, d_model * 4, dropout,
                                                   batch_first=True, norm_first=True)
                self.enc = nn.TransformerEncoder(layer, n_layers)
                self.head = nn.Linear(num_patches * d_model, horizon)

            def forward(self, x: Any) -> Any:
                mean = x.mean(dim=2, keepdim=True)
                std = x.std(dim=2, keepdim=True).clamp_min(1e-5)
                z = (x - mean) / std                       # [B,C,L]
                b, c, length = z.shape
                patches = z.unfold(2, self.patch, self.stride)      # [B,C,N,P]
                h = self.embed(patches.reshape(b * c, self.num_patches, self.patch))
                h = self.enc(h + self.pos)
                out = self.head(h.reshape(b * c, -1)).reshape(b, c, horizon)
                return out * std + mean

        return _PatchTST()

    def _train_loop(self, ctx: TrainContext, torch: Any, nn: Any, model: Any, opt: Any,
                    xt: Any, yt: Any, batch: int, epochs: int, ctl: TrainControl,
                    start_step: int = 0) -> None:
        lossf = nn.MSELoss()
        n = xt.shape[0]
        step, stopped = 0, False
        total_steps = max(1, ((n + batch - 1) // batch) * epochs)
        reporter = MetricsReporter(getattr(ctx, "progress", None), base=15, span=65)

        def writer(ckpt_dir: Path) -> None:
            control_support.save_state_for_ctx(
                ctx, ckpt_dir, optimizer=opt, step=step, epoch=epoch + 1,
                strategy=self.name,
                model_save=lambda d: torch.save({"state_dict": model.state_dict()},
                                                str(d / "model.pt")))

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
                loss = lossf(model(xt[idx]), yt[idx])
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

    def _evaluate(self, torch: Any, model: Any, xt: Any, yt: Any) -> dict[str, float]:
        model.eval()
        with torch.no_grad():
            pred = model(xt).reshape(-1).cpu().tolist()
        return forecast_metrics(pred, yt.reshape(-1).cpu().tolist())

    def _save(self, ctx: TrainContext, torch: Any, model: Any, context: int, horizon: int,
              patch: int, stride: int, targets: list[str], id_col: str | None,
              time_col: str | None) -> TrainArtifact:
        out_dir = ctx.work / "adapter"
        out_dir.mkdir(parents=True, exist_ok=True)
        meta = {"strategy": self.name, "context_length": context, "prediction_length": horizon,
                "patch_length": patch, "stride": stride, "targets": targets,
                "id_col": id_col, "time_col": time_col, "channels": len(targets)}
        torch.save({"state_dict": model.state_dict(), "config": meta}, str(out_dir / "model.pt"))
        (out_dir / "encoders.json").write_text(json.dumps(meta, ensure_ascii=False), encoding="utf-8")
        (out_dir / "train_meta.json").write_text(json.dumps(meta, ensure_ascii=False), encoding="utf-8")
        files = sorted(p.relative_to(out_dir).as_posix() for p in out_dir.rglob("*") if p.is_file())
        _hfp._report(ctx, "upload", 92)
        artifact = _hfp._upload(ctx, out_dir, files)
        artifact.metrics.update({"modality": "timeseries", "task": "forecasting"})
        return artifact


register(STRATEGY, "patchtst")(PatchTSTStrategy())
