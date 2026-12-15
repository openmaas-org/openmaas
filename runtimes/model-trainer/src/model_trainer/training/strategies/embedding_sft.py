# AI-MaaS - AI Model as a Service Platform
# Copyright (c) 2026 清如许 <solomonxu@163.com>
# SPDX-License-Identifier: Apache-2.0

"""句向量微调策略（sentence-transformers）：三元组 MNRL / 句对余弦损失。"""

from __future__ import annotations

import logging
from pathlib import Path
from typing import Any

from model_trainer.training.control import TrainControl
from model_trainer.config.registry import STRATEGY, register
from model_trainer.training.contracts import TrainContext
from model_trainer.training.strategies.hf_peft import HfPeftStrategy
from model_trainer.training.strategies.st_compat import patch_trainer_compat
from model_trainer.training.types import TrainArtifact

logger = logging.getLogger(__name__)

_hfp = HfPeftStrategy()


@register(STRATEGY, "embedding-sft")
class EmbeddingSftStrategy:
    """句向量微调（name="embedding-sft"）。"""

    name = "embedding-sft"

    def train(self, ctx: TrainContext) -> TrainArtifact:
        from torch.utils.data import DataLoader  # noqa: PLC0415
        from sentence_transformers import InputExample, SentenceTransformer, losses  # noqa: PLC0415

        patch_trainer_compat()   # ST/transformers 版本兼容
        _hfp._report(ctx, "model", 5)
        ctx.log(f"[EMB] start samples={len(ctx.records)} model={ctx.base_src}")
        resume = getattr(ctx, "resume_dir", None)
        model = SentenceTransformer(str(resume) if resume else ctx.base_src,
                                    device=ctx.config.device)
        if resume:
            ctx.log(f"从检查点恢复训练：{resume}")
        examples, has_triplet = self._examples(ctx, InputExample)
        _hfp._report(ctx, "prepare-data", 10)
        loader = DataLoader(examples, batch_size=max(1, ctx.config.per_device_batch_size), shuffle=True)
        loss = losses.MultipleNegativesRankingLoss(model) if has_triplet \
            else losses.CosineSimilarityLoss(model)
        epochs = max(1, int(ctx.config.epochs))
        ctl = TrainControl.from_ctx(ctx, log=ctx.log)
        writer = lambda ckpt_dir: model.save(str(ckpt_dir))  # noqa: E731
        steps_per_epoch = max(1, len(loader))
        for epoch in range(epochs):
            ctl.wait_if_paused()
            model.fit(train_objectives=[(loader, loss)], epochs=1, warmup_steps=0,
                      show_progress_bar=False, output_path=str(ctx.work / "ckpt"))
            step = (epoch + 1) * steps_per_epoch
            _hfp._report(ctx, "train", 12 + int(70 * (epoch + 1) / epochs), step,
                         steps_per_epoch * epochs)
            directives = ctl.tick(step=step, epoch=epoch + 1)
            if directives.save:
                ctl.save(writer, step=step, epoch=epoch + 1, reason=directives.reason)
            if directives.stop:
                break
        _hfp._report(ctx, "save", 85)

        adapter_dir = ctx.work / "adapter"
        model.save(str(adapter_dir))
        self._write_meta(ctx, adapter_dir)
        # 含子目录（如 1_Pooling）：按相对路径列出
        files = sorted(p.relative_to(adapter_dir).as_posix()
                       for p in adapter_dir.rglob("*") if p.is_file())
        _hfp._report(ctx, "upload", 92)
        artifact = _hfp._upload(ctx, adapter_dir, files)
        artifact.metrics.update({"modality": "text", "task": "embedding",
                                 "embeddingDim": int(model.get_sentence_embedding_dimension() or 0)})
        ctx.log(f"[EMB] done files={files}")
        return artifact

    def _examples(self, ctx: TrainContext, InputExample: Any) -> tuple[list[Any], bool]:
        examples, has_triplet = [], False
        for rec in ctx.records:
            if rec.get("negative"):
                examples.append(InputExample(texts=[rec["query"], rec["positive"], rec["negative"]]))
                has_triplet = True
            elif rec.get("negative") is None and rec.get("query") is not None and rec.get("positive"):
                examples.append(InputExample(texts=[rec["query"], rec["positive"]]))
            elif rec.get("text_a") is not None:
                examples.append(InputExample(texts=[rec["text_a"], rec["text_b"]],
                                             label=float(rec.get("label", 0.0))))
        return examples, has_triplet

    def _write_meta(self, ctx: TrainContext, adapter_dir: Path) -> None:
        import json  # noqa: PLC0415

        (adapter_dir / "train_meta.json").write_text(
            json.dumps({"strategy": self.name, "samples": len(ctx.records)}, ensure_ascii=False),
            encoding="utf-8")


register(STRATEGY, "embedding-sft")(EmbeddingSftStrategy())
