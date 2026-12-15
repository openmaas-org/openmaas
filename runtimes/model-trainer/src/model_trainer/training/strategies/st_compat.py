# AI-MaaS - AI Model as a Service Platform
# Copyright (c) 2026 清如许 <solomonxu@163.com>
# SPDX-License-Identifier: Apache-2.0

"""sentence-transformers ↔ transformers 版本兼容垫片。

ST 3.2.x 的 Trainer.compute_loss 不接受 transformers(≥4.46) 传入的
``num_items_in_batch``。这里做最小兼容：丢弃该关键字，避免版本不匹配报错。
（后续统一升级 ST/transformers 后可移除此垫片。）
"""

from __future__ import annotations

import logging

logger = logging.getLogger(__name__)


def _patch(cls: object) -> int:
    orig = getattr(cls, "compute_loss", None)
    if orig is None or getattr(orig, "_maas_patched", False):
        return 0

    def patched(self, *args, **kwargs):  # noqa: ANN001, ANN002, ANN003
        kwargs.pop("num_items_in_batch", None)
        return orig(self, *args, **kwargs)

    patched._maas_patched = True   # noqa: SLF001 - 标记避免重复包装
    setattr(cls, "compute_loss", patched)
    return 1


def patch_trainer_compat() -> int:
    """为 ST/CrossEncoder Trainer 打兼容垫片；返回打补丁数量。"""
    patched = 0
    try:
        from sentence_transformers import SentenceTransformerTrainer  # noqa: PLC0415

        patched += _patch(SentenceTransformerTrainer)
    except Exception:  # noqa: BLE001
        pass
    try:  # 交叉编码器训练器（不同版本位置不一）
        from sentence_transformers.cross_encoder import CrossEncoderTrainer  # noqa: PLC0415

        patched += _patch(CrossEncoderTrainer)
    except Exception:  # noqa: BLE001
        pass
    if patched:
        logger.info("[ST COMPAT] patched %d trainer(s) for num_items_in_batch", patched)
    return patched
