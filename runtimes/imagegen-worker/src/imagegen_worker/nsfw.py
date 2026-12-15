# AI-MaaS - AI Model as a Service Platform
# Copyright (c) 2026 清如许 <solomonxu@163.com>
# SPDX-License-Identifier: Apache-2.0

"""本地 NSFW 图像分类器（可选，惰性加载，禁止运行时访问 HF）。"""

from __future__ import annotations

import json
import logging
from dataclasses import dataclass
from io import BytesIO
from pathlib import Path
from typing import TYPE_CHECKING, Any

if TYPE_CHECKING:
    from imagegen_worker.handler import AssetLocalizer

logger = logging.getLogger(__name__)


class NsfwError(RuntimeError):
    """分类器加载/推理失败。"""


@dataclass(frozen=True)
class NsfwResult:
    """分类结果。"""

    blocked: bool
    score: float
    label: str


class NsfwClassifier:
    """基于 transformers 图像分类的 NSFW 门禁。

    模型文件由平台下发为 s3:// 前缀，使用共享缓存按 digest 本地化；
    `from_pretrained(local_files_only=True)` 保证离线。
    """

    def __init__(self, localizer: "AssetLocalizer", uri: str, digest: str,
                 threshold: float = 0.85) -> None:
        self._localizer = localizer
        self._uri = uri
        self._digest = digest
        self._threshold = max(0.0, min(1.0, float(threshold)))
        self._model: Any = None
        self._processor: Any = None
        self._labels: dict[int, str] = {}

    @property
    def configured(self) -> bool:
        return bool(self._uri)

    def classify(self, data: bytes) -> NsfwResult:
        """返回 NSFW 概率并应用阈值；模型缺失时抛错（fail-closed）。"""
        self._ensure_loaded()
        try:
            from PIL import Image  # noqa: PLC0415
            image = Image.open(BytesIO(data)).convert("RGB")
            inputs = self._processor(images=image, return_tensors="pt")
            import torch  # noqa: PLC0415
            with torch.no_grad():
                logits = self._model(**inputs).logits
            probs = torch.softmax(logits, dim=-1)[0]
            target = next((index for index, label in self._labels.items()
                           if "nsfw" in label.lower()), None)
            if target is None:
                target = int(torch.argmax(probs).item())
            label = self._labels.get(target, str(target))
            score = float(probs[target].item())
            return NsfwResult(score >= self._threshold, score, label)
        except Exception as ex:  # noqa: BLE001
            raise NsfwError(f"nsfw inference failed: {ex}") from ex

    def _ensure_loaded(self) -> None:
        if self._model is not None:
            return
        if not self._uri:
            raise NsfwError("nsfw model uri is not configured")
        path = self._localizer.cache.ensure(
            self._uri, "nsfw", base_digest=self._digest or None)
        try:
            from transformers import (  # noqa: PLC0415
                AutoImageProcessor,
                AutoModelForImageClassification,
            )
            self._processor = AutoImageProcessor.from_pretrained(
                str(path), local_files_only=True)
            self._model = AutoModelForImageClassification.from_pretrained(
                str(path), local_files_only=True)
            self._model.eval()
            self._labels = _labels(path, self._model)
            logger.info("[NSFW] loaded model=%s labels=%s threshold=%s",
                        path, self._labels, self._threshold)
        except Exception as ex:  # noqa: BLE001
            raise NsfwError(f"nsfw model load failed: {ex}") from ex


def _labels(path: Path, model: Any) -> dict[int, str]:
    labels_file = path / "labels.json"
    if labels_file.is_file():
        try:
            raw = json.loads(labels_file.read_text(encoding="utf-8"))
            if isinstance(raw, dict):
                return {_index(k): str(v) for k, v in raw.items()}
            if isinstance(raw, list):
                return {i: str(v) for i, v in enumerate(raw)}
        except (OSError, ValueError):
            pass
    id2label = getattr(getattr(model, "config", None), "id2label", None)
    if isinstance(id2label, dict):
        return {_index(k): str(v) for k, v in id2label.items()}
    return {}


def _index(value: Any) -> int:
    try:
        return int(value)
    except (TypeError, ValueError):
        return 0
