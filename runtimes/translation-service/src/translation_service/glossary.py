"""术语表加载与解析。

兼容两种文件：
- 旧版扁平 ``source->target`` JSON（全部术语）；
- 新版 ``profiles`` JSON（全部/通用/商务/文化遗产等）。
"""

from __future__ import annotations

import json
import logging
from dataclasses import dataclass
from pathlib import Path

logger = logging.getLogger(__name__)

Glossary = dict[tuple[str, str], dict[str, str]]


@dataclass(frozen=True)
class GlossaryProfile:
    """一个可选择的术语表配置。"""

    id: str
    name: str
    terms: Glossary

    @property
    def term_count(self) -> int:
        """术语总数（按方向累加）。"""
        return sum(len(terms) for terms in self.terms.values())


def load_glossary(path: str | Path) -> Glossary:
    """加载旧版扁平术语表；文件缺失时返回空表。"""
    data = _read_json(path)
    return _parse_pairs(data or {})


def load_glossary_profiles(path: str | Path) -> tuple[dict[str, GlossaryProfile], str]:
    """加载术语表配置；返回 profiles 与默认 profile id。"""
    data = _read_json(path)
    if not data:
        return {}, ""
    raw_profiles = data.get("profiles")
    if not isinstance(raw_profiles, dict):
        terms = _parse_pairs(data)
        profile = GlossaryProfile("all", "全部术语", terms)
        return {"all": profile}, "all"
    profiles: dict[str, GlossaryProfile] = {}
    for profile_id, raw in raw_profiles.items():
        if not isinstance(profile_id, str) or not isinstance(raw, dict):
            continue
        pairs = raw.get("pairs", raw)
        if not isinstance(pairs, dict):
            logger.warning("[TRANSLATION GLOSSARY] invalid profile=%s", profile_id)
            continue
        profiles[profile_id] = GlossaryProfile(
            profile_id,
            str(raw.get("name") or profile_id),
            _parse_pairs(pairs),
        )
    default = str(data.get("default") or "")
    if default not in profiles:
        default = next(iter(profiles), "")
    return profiles, default


def _read_json(path: str | Path) -> dict:
    """读取 JSON；文件缺失或损坏时返回空对象。"""
    file = Path(path)
    if not file.exists():
        return {}
    try:
        data = json.loads(file.read_text(encoding="utf-8"))
    except Exception:
        logger.exception("[TRANSLATION GLOSSARY] parse failed path=%s", path)
        return {}
    return data if isinstance(data, dict) else {}


def _parse_pairs(data: dict) -> Glossary:
    """解析 ``source->target`` 到术语映射。"""
    result: Glossary = {}
    for pair, terms in data.items():
        if not isinstance(pair, str) or "->" not in pair or not isinstance(terms, dict):
            logger.warning("[TRANSLATION GLOSSARY] invalid pair=%s", pair)
            continue
        source, target = pair.split("->", 1)
        result[(source.strip(), target.strip())] = {
            str(k): str(v) for k, v in terms.items() if k and v is not None
        }
    return result
