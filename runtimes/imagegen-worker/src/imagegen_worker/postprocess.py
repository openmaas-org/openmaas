# AI-MaaS - AI Model as a Service Platform
# Copyright (c) 2026 清如许 <solomonxu@163.com>
# SPDX-License-Identifier: Apache-2.0

"""图像后处理：水印与 NSFW 门禁（Step 4 基础实现）。"""

from __future__ import annotations

import logging
from io import BytesIO
from typing import Any

from imagegen_worker.settings import ImageGenSettings

logger = logging.getLogger(__name__)


class PostprocessError(RuntimeError):
    """后处理失败/策略不可用。"""


class NsfwBlocked(PostprocessError):
    """NSFW 分类器判定拦截。"""

    def __init__(self, score: float, label: str) -> None:
        super().__init__(f"nsfw blocked score={score:.3f} label={label}")
        self.score = score
        self.label = label


def classify_image(data: bytes, *, nsfw: bool, classifier: Any | None = None) -> None:
    """执行 NSFW 分类；关闭时直接返回（调用方仍上报阶段完成）。"""
    if not nsfw:
        return
    if classifier is None:
        raise PostprocessError("NSFW classifier is not configured")
    result = classifier.classify(data)
    if result.blocked:
        raise NsfwBlocked(result.score, result.label)


def watermark_image(data: bytes, *, watermark: bool,
                    settings: ImageGenSettings) -> tuple[bytes, bool]:
    """执行水印；关闭时原样返回（调用方仍上报阶段完成）。"""
    if not watermark:
        return data, False
    return _watermark(data, settings.imagegen_watermark_text), True


def postprocess(data: bytes, *, watermark: bool, nsfw: bool,
                settings: ImageGenSettings,
                classifier: Any | None = None) -> tuple[bytes, bool]:
    """兼容入口：分类 + 水印；新调用方应分阶段上报。"""
    classify_image(data, nsfw=nsfw, classifier=classifier)
    return watermark_image(data, watermark=watermark, settings=settings)


def _watermark(data: bytes, text: str) -> bytes:
    try:
        from PIL import Image, ImageDraw, ImageFont  # noqa: PLC0415
    except Exception as ex:  # noqa: BLE001
        raise PostprocessError("pillow not installed for watermark") from ex
    try:
        image = Image.open(BytesIO(data)).convert("RGBA")
        draw = ImageDraw.Draw(image)
        font = ImageFont.load_default()
        label = (text or "AI-MaaS").strip() or "AI-MaaS"
        box = draw.textbbox((0, 0), label, font=font)
        x = max(8, image.width - (box[2] - box[0]) - 12)
        y = max(8, image.height - (box[3] - box[1]) - 12)
        draw.text((x, y), label, font=font, fill=(255, 255, 255, 190),
                  stroke_width=2, stroke_fill=(0, 0, 0, 190))
        buffer = BytesIO()
        image.convert("RGB").save(buffer, format="PNG")
        return buffer.getvalue()
    except PostprocessError:
        raise
    except Exception as ex:  # noqa: BLE001
        raise PostprocessError(f"watermark failed: {ex}") from ex
