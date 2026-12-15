# AI-MaaS - AI Model as a Service Platform
# Copyright (c) 2026 清如许 <solomonxu@163.com>
# SPDX-License-Identifier: Apache-2.0

"""点云分类（PointNet++ 自实现，模态 ``3d``）。

- 输入：``[B, N, 3]``（2D 点自动补 z=0），单位球归一化 + 随机旋转/缩放/抖动；
- 结构：两级 Set Abstraction（FPS 采样 + ball query + 共享 MLP + 最大池化）→ 全局特征 → 分类头；
- 训练：从零训练（基模仅占位），交叉熵；指标 accuracy / macro-F1；
- 产物：``model.pt`` + ``labels.json`` + ``train_meta.json``。
"""

from __future__ import annotations

import json
import logging
from pathlib import Path
from typing import Any

from model_trainer.training.checkpoint import restore_state_dict
from model_trainer.training.control import TrainControl
from model_trainer.config.registry import STRATEGY, register
from model_trainer.training.contracts import TrainContext
from model_trainer.training.strategies.hf_peft import HfPeftStrategy
from model_trainer.training.types import TrainArtifact

logger = logging.getLogger(__name__)

_hfp = HfPeftStrategy()


def farthest_point_sample(torch: Any, xyz: Any, npoint: int) -> Any:
    """最远点采样（FPS）：[B,N,3] → [B,npoint] 索引。"""
    b, n, _ = xyz.shape
    device = xyz.device
    idx = torch.zeros(b, npoint, dtype=torch.long, device=device)
    dist = torch.full((b, n), 1e10, device=device)
    farthest = torch.zeros(b, dtype=torch.long, device=device)
    batch = torch.arange(b, device=device)
    for i in range(npoint):
        idx[:, i] = farthest
        centroid = xyz[batch, farthest].view(b, 1, 3)
        d = torch.sum((xyz - centroid) ** 2, dim=2)
        dist = torch.minimum(dist, d)
        farthest = torch.max(dist, dim=1)[1]
    return idx


def index_points(torch: Any, points: Any, idx: Any) -> Any:
    """按索引取点：points [B,N,C] + idx [B,S] 或 [B,S,K] → [B,S,C] / [B,S,K,C]。"""
    b = points.shape[0]
    if idx.dim() == 2:
        batch = torch.arange(b, device=points.device).view(b, 1)
        return points[batch, idx]
    batch = torch.arange(b, device=points.device).view(b, 1, 1)
    return points[batch, idx]


def ball_query(torch: Any, radius: float, nsample: int, xyz: Any, new_xyz: Any) -> Any:
    """球查询：new_xyz [B,S,3] → [B,S,nsample] 邻居索引（不足回退最近点）。"""
    d = torch.cdist(new_xyz, xyz)                       # [B,S,N]
    idx = d.topk(min(nsample, xyz.shape[1]), dim=2, largest=False)[1]
    first = idx[:, :, :1].expand(-1, -1, nsample - idx.shape[2]) if idx.shape[2] < nsample else None
    if first is not None:
        idx = torch.cat([idx, first], dim=2)
    return idx


class SetAbstraction:
    """构造 Set Abstraction 层（延迟导入 torch，便于无 torch 环境导入模块）。"""

    @staticmethod
    def build(torch: Any, in_ch: int, mlp: tuple[int, ...], npoint: int, radius: float,
              nsample: int) -> Any:
        nn = torch.nn

        class SA(nn.Module):
            def __init__(self) -> None:
                super().__init__()
                self.npoint, self.radius, self.nsample = npoint, radius, nsample
                layers, last = [], in_ch + 3
                for out in mlp:
                    layers += [nn.Conv2d(last, out, 1, bias=False), nn.BatchNorm2d(out), nn.ReLU()]
                    last = out
                self.mlp = nn.Sequential(*layers)

            def forward(self, xyz: Any, features: Any) -> tuple[Any, Any]:
                idx = farthest_point_sample(torch, xyz, min(self.npoint, xyz.shape[1]))
                new_xyz = index_points(torch, xyz, idx)
                neigh = ball_query(torch, self.radius, self.nsample, xyz, new_xyz)
                pts = index_points(torch, xyz, neigh)                 # [B,S,K,3]
                grouped = pts - new_xyz.unsqueeze(2)
                if features is not None:
                    feat = index_points(torch, features, neigh)
                    grouped = torch.cat([grouped, feat], dim=3)
                b, s, k, c = grouped.shape
                out = self.mlp(grouped.view(b, s, k, c).permute(0, 3, 1, 2)).max(dim=3)[0]
                return new_xyz, out.permute(0, 2, 1)

        return SA()


def build_model(torch: Any, num_classes: int) -> Any:
    """构造 PointNet++ 分类模型（两级 SA + 分类头）。"""
    nn = torch.nn
    sa1 = SetAbstraction.build(torch, 0, (64, 64, 128), 512, 0.2, 32)
    sa2 = SetAbstraction.build(torch, 128, (128, 128, 256), 128, 0.4, 64)

    class PointNet2(nn.Module):
        def __init__(self) -> None:
            super().__init__()
            self.sa1, self.sa2 = sa1, sa2
            self.head = nn.Sequential(nn.Linear(256, 256), nn.ReLU(), nn.Dropout(0.3),
                                      nn.Linear(256, num_classes))

        def forward(self, xyz: Any) -> Any:
            xyz = xyz - xyz.mean(dim=1, keepdim=True)
            xyz = xyz / (xyz.norm(dim=2, keepdim=True).max(dim=1, keepdim=True)[0] + 1e-6)
            l1_xyz, l1 = self.sa1(xyz, None)
            _, feat = self.sa2(l1_xyz, l1)
            return self.head(feat.max(dim=1)[0])

    return PointNet2()


def accuracy_and_f1(torch: Any, preds: list[int], labels: list[int], classes: int) -> dict[str, float]:
    """accuracy 与 macro-F1。"""
    if not labels:
        return {"accuracy": 0.0, "macroF1": 0.0}
    acc = sum(int(p == y) for p, y in zip(preds, labels)) / len(labels)
    f1s: list[float] = []
    for c in range(classes):
        tp = sum(1 for p, y in zip(preds, labels) if p == c and y == c)
        fp = sum(1 for p, y in zip(preds, labels) if p == c and y != c)
        fn = sum(1 for p, y in zip(preds, labels) if p != c and y == c)
        denom = 2 * tp + fp + fn
        if denom:
            f1s.append(2 * tp / denom)
    return {"accuracy": round(acc, 6), "macroF1": round(sum(f1s) / len(f1s), 6) if f1s else 0.0}


@register(STRATEGY, "pointnet2-class")
class PointNet2ClassStrategy:
    """点云分类（name="pointnet2-class"）。"""

    name = "pointnet2-class"

    # bundle mmap 缓存（同一 npy 只打开一次；进程内单作业，train 开始时清空）
    _bundles: dict[str, Any] = {}

    def _bundle(self, np: Any, path: str) -> Any:
        """按路径缓存 mmap 数组（最多 8 个文件，避免 FD/映射累积）。"""
        arr = self._bundles.get(path)
        if arr is None:
            if len(self._bundles) >= 8:
                self._bundles.pop(next(iter(self._bundles)))
            arr = np.load(path, mmap_mode="r")
            self._bundles[path] = arr
        return arr

    def train(self, ctx: TrainContext) -> TrainArtifact:
        import torch  # noqa: PLC0415

        _hfp._report(ctx, "prepare-data", 2)
        self._bundles.clear()
        hyper = dict(getattr(ctx.spec, "hyperparams", None) or {})
        npoints = int(hyper.get("num_points", 1024) or 1024)
        records = ctx.records
        labels = sorted({r["label"] for r in records})
        label_map = {name: i for i, name in enumerate(labels)}
        ctx.log(f"[3D] start samples={len(records)} classes={len(labels)} points={npoints}")
        device = ctx.config.device
        model = build_model(torch, len(labels)).to(device)
        opt = torch.optim.AdamW(model.parameters(), lr=float(ctx.config.lr),
                                weight_decay=float(hyper.get("weight_decay", 1e-4) or 1e-4))
        val = max(1, int(len(records) * float(hyper.get("val_ratio", 0.2) or 0.2)))
        val_records, train_records = records[:val], records[val:] or records
        if getattr(ctx, "resume_dir", None):
            restore_state_dict(model, Path(ctx.resume_dir) / "model.pt", device=device)
        ctl = TrainControl.from_ctx(ctx, log=ctx.log)
        epoch_loss = self._loop(ctx, torch, model, opt, train_records, label_map, device,
                                npoints, ctl)
        _hfp._report(ctx, "save", 85)
        metrics = {"samples": len(records), "classes": len(labels),
                   "trainLoss": round(epoch_loss, 6)}
        metrics.update(self._eval(ctx, torch, model, val_records, label_map, device, npoints))
        if not ctx.main_process:
            _hfp._report(ctx, "cleanup", 99)
            return TrainArtifact(uri="", checksum="", size_bytes=0, files=[], metrics={})
        artifact = self._save(ctx, torch, model, label_map, npoints, metrics)
        ctx.log(f"[3D] done metrics={metrics}")
        return artifact

    # ---- 数据 ----
    def _points(self, torch: Any, rec: dict[str, Any], npoints: int) -> Any:
        """读取单样本并归一化/重采样为 [npoints,3]。"""
        import numpy as np  # noqa: PLC0415

        if rec.get("bundle"):
            arr = self._bundle(np, rec["bundle"])[int(rec["index"])]
        else:
            arr = self._read_file(np, Path(str(rec["path"])))
        arr = np.asarray(arr, dtype="float32")
        if arr.ndim != 2 or arr.shape[0] == 0:
            raise ValueError(f"点云形状非法: {rec.get('id')} shape={arr.shape}")
        if arr.shape[1] == 2:
            arr = np.concatenate([arr, np.zeros((arr.shape[0], 1), dtype="float32")], axis=1)
        arr = arr[:, :3]
        if arr.shape[0] != npoints:
            take = np.random.choice(arr.shape[0], npoints, replace=arr.shape[0] < npoints)
            arr = arr[take]
        arr = arr - arr.mean(axis=0, keepdims=True)
        scale = float(np.max(np.linalg.norm(arr, axis=1))) or 1.0
        return torch.tensor(arr / scale)

    def _read_file(self, np: Any, path: Path) -> Any:
        """读取 .npy/.txt/.ply/.pcd（文本或 ascii）。"""
        suffix = path.suffix.lower()
        if suffix == ".npy":
            return np.load(path)
        if suffix in (".txt", ".xyz"):
            return np.loadtxt(path, dtype="float32")
        lines = path.read_text(encoding="utf-8", errors="ignore").splitlines()
        rows = []
        for line in lines:
            parts = line.split()
            if len(parts) < 3:
                continue
            try:
                rows.append([float(parts[0]), float(parts[1]), float(parts[2])])
            except ValueError:
                continue
        return np.asarray(rows, dtype="float32")

    def _augment(self, torch: Any, pts: Any) -> Any:
        """训练增强：绕 z 随机旋转 + 缩放 + 抖动。"""
        theta = float(torch.rand(1).item() * 6.283185307179586)
        c, s = torch.cos(torch.tensor(theta)), torch.sin(torch.tensor(theta))
        rot = torch.tensor([[c, -s, 0.0], [s, c, 0.0], [0.0, 0.0, 1.0]], dtype=pts.dtype)
        pts = pts @ rot.T
        pts = pts * (0.9 + 0.2 * float(torch.rand(1).item()))
        return pts + torch.randn_like(pts) * 0.01

    # ---- 训练/评估 ----
    def _loop(self, ctx: TrainContext, torch: Any, model: Any, opt: Any,
              records: list[dict[str, Any]], label_map: dict[str, int], device: str,
              npoints: int, ctl: TrainControl) -> float:
        epochs = max(1, int(ctx.config.epochs))
        batch = max(1, int(ctx.config.per_device_batch_size))
        writer = self._checkpoint_writer(torch, model)
        total_steps = max(1, len(records) * epochs)   # step 按样本计数
        step, last = 0, 0.0
        for epoch in range(epochs):
            model.train()
            order = list(range(len(records)))
            epoch_loss, nb = 0.0, 0
            opt.zero_grad(set_to_none=True)
            for i, idx in enumerate(order):
                rec = records[idx]
                pts = self._augment(torch, self._points(torch, rec, npoints)).unsqueeze(0).to(device)
                target = torch.tensor([label_map[rec["label"]]], device=device)
                loss = torch.nn.functional.cross_entropy(model(pts), target) / batch
                loss.backward()
                epoch_loss += float(loss.detach().cpu()) * batch
                if (i + 1) % batch == 0:
                    opt.step()
                    opt.zero_grad(set_to_none=True)
                step += 1
                directives = ctl.tick(step=step, epoch=epoch + 1, optimizer=opt)
                if directives.save:
                    ctl.save(writer, step=step, epoch=epoch + 1, reason=directives.reason)
                if directives.stop:
                    return epoch_loss / max(1, i + 1)
                if step % 10 == 0 or step == total_steps:
                    pct = min(80, int(15 + 65 * step / total_steps))
                    _hfp._report(ctx, "train", pct, step, total_steps,
                                 {"loss": round(epoch_loss / max(1, i + 1), 6)})
                nb += 1
            opt.step()
            opt.zero_grad(set_to_none=True)
            last = epoch_loss / max(1, nb)
        return last

    def _eval(self, ctx: TrainContext, torch: Any, model: Any, records: list[dict[str, Any]],
              label_map: dict[str, int], device: str, npoints: int) -> dict[str, Any]:
        if not records:
            return {}
        model.eval()
        preds, labels = [], []
        with torch.no_grad():
            for rec in records:
                pts = self._points(torch, rec, npoints).unsqueeze(0).to(device)
                pred = int(model(pts).argmax(dim=1).item())
                preds.append(pred)
                labels.append(label_map[rec["label"]])
        return accuracy_and_f1(torch, preds, labels, len(label_map))

    def _checkpoint_writer(self, torch: Any, model: Any) -> Any:
        def writer(ckpt_dir: Path) -> None:
            torch.save(model.state_dict(), str(ckpt_dir / "model.pt"))
        return writer

    def _save(self, ctx: TrainContext, torch: Any, model: Any, label_map: dict[str, int],
              npoints: int, metrics: dict[str, Any]) -> TrainArtifact:
        out_dir = ctx.work / "adapter"
        out_dir.mkdir(parents=True, exist_ok=True)
        torch.save(model.state_dict(), str(out_dir / "model.pt"))
        (out_dir / "labels.json").write_text(json.dumps(label_map, ensure_ascii=False, indent=2),
                                             encoding="utf-8")
        (out_dir / "train_meta.json").write_text(
            json.dumps({"strategy": self.name, "num_points": npoints, **metrics},
                       ensure_ascii=False), encoding="utf-8")
        files = sorted(p.relative_to(out_dir).as_posix() for p in out_dir.rglob("*") if p.is_file())
        _hfp._report(ctx, "upload", 92)
        artifact = _hfp._upload(ctx, out_dir, files)
        artifact.metrics.update({"modality": "3d", "task": "pointcloud-classification", **metrics})
        return artifact


register(STRATEGY, "pointnet2-class")(PointNet2ClassStrategy())
