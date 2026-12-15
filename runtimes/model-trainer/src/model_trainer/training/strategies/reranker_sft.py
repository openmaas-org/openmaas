# AI-MaaS - AI Model as a Service Platform
# Copyright (c) 2026 清如许 <solomonxu@163.com>
# SPDX-License-Identifier: Apache-2.0

"""重排（Cross-Encoder）微调策略：句对 + 相关性标签。"""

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


@register(STRATEGY, "reranker-sft")
class RerankerSftStrategy:
    """Cross-Encoder 重排微调（name="reranker-sft"）。"""

    name = "reranker-sft"

    def train(self, ctx: TrainContext) -> TrainArtifact:
        from torch.utils.data import DataLoader  # noqa: PLC0415
        from sentence_transformers import CrossEncoder, InputExample  # noqa: PLC0415

        patch_trainer_compat()   # ST/transformers 版本兼容
        _hfp._report(ctx, "model", 5)
        ctx.log(f"[RERANK] start samples={len(ctx.records)} model={ctx.base_src}")
        resume = getattr(ctx, "resume_dir", None)
        model = CrossEncoder(str(resume) if resume else ctx.base_src,
                             num_labels=1, device=ctx.config.device)
        if resume:
            ctx.log(f"从检查点恢复训练：{resume}")
        examples = [InputExample(texts=[r.get("text_a", ""), r.get("text_b", "")],
                                 label=float(r.get("label", 0.0))) for r in ctx.records]
        _hfp._report(ctx, "prepare-data", 10)
        loader = DataLoader(examples, batch_size=max(1, ctx.config.per_device_batch_size), shuffle=True)
        epochs = max(1, int(ctx.config.epochs))
        ctl = TrainControl.from_ctx(ctx, log=ctx.log)
        writer = lambda ckpt_dir: model.save(str(ckpt_dir))  # noqa: E731
        steps_per_epoch = max(1, len(loader))
        for epoch in range(epochs):
            ctl.wait_if_paused()
            try:
                model.fit(train_dataloader=loader, epochs=1, show_progress_bar=False,
                          output_path=str(ctx.work / "ckpt"))
            except TypeError:  # 兼容不同版本签名
                model.fit(loader, epochs=1, show_progress_bar=False,
                          output_path=str(ctx.work / "ckpt"))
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
        import json  # noqa: PLC0415

        (adapter_dir / "train_meta.json").write_text(
            json.dumps({"strategy": self.name, "samples": len(ctx.records)}, ensure_ascii=False),
            encoding="utf-8")
        files = sorted(p.relative_to(adapter_dir).as_posix()
                       for p in adapter_dir.rglob("*") if p.is_file())
        _hfp._report(ctx, "upload", 92)
        artifact = _hfp._upload(ctx, adapter_dir, files)
        artifact.metrics.update({"modality": "text", "task": "reranking"})
        ctx.log(f"[RERANK] done files={files}")
        return artifact


register(STRATEGY, "reranker-sft")(RerankerSftStrategy())
