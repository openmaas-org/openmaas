"""模型 manifest：方向、引擎、许可证与发布状态。"""

from __future__ import annotations

import json
import logging
from pathlib import Path
from typing import Literal

from pydantic import BaseModel, Field

from translation_service.languages import canonical_language

logger = logging.getLogger(__name__)


class ModelEntry(BaseModel):
    """单个翻译方向。"""

    source: str
    target: str
    engine: Literal["argos", "opus", "llm", "m2m100"]
    model: str
    license: str
    commercial: bool
    status: Literal["enabled", "degraded", "disabled"] = "disabled"
    mode: Literal["fast", "standard", "high"] = "standard"
    priority: int = 100
    quality_profile: str | None = None
    base_url: str | None = None
    model_path: str | None = None
    note: str | None = None


class Manifest(BaseModel):
    """manifest 根对象。"""

    schema_version: str = "0.2.0"
    pairs: list[ModelEntry] = Field(default_factory=list)


def load_manifest(path: str | Path) -> list[ModelEntry]:
    """读取 manifest；文件不存在时返回空列表。"""
    file = Path(path)
    if not file.exists():
        logger.warning("[TRANSLATION MANIFEST] not found path=%s", path)
        return []
    try:
        data = json.loads(file.read_text(encoding="utf-8"))
        manifest = Manifest.model_validate(data)
    except Exception:
        logger.exception("[TRANSLATION MANIFEST] parse failed path=%s", path)
        return []
    result: list[ModelEntry] = []
    for entry in manifest.pairs:
        source = canonical_language(entry.source)
        target = canonical_language(entry.target)
        if source is None or target is None:
            logger.warning("[TRANSLATION MANIFEST] invalid language skip %s->%s",
                           entry.source, entry.target)
            continue
        result.append(entry.model_copy(update={"source": source, "target": target}))
    return result
