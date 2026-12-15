"""语言展示顺序与分组。

排序是产品默认值，不改变 manifest 是否可用；
后端只返回优先级和分组，前端按分组渲染。
"""

from __future__ import annotations

SOURCE_ORDER = ["zh-CN", "en", "ja", "ko", "fr", "de", "es", "ru", "pt-BR", "ar", "it", "nl", "pl", "tr", "vi", "fa", "id", "ms", "cs", "sv", "da", "nb", "uk", "hi", "he", "th", "el", "bg", "cy", "et", "eu", "kk", "lv", "ca", "fi", "hu", "ro", "sk", "sl", "sq", "sr", "lb", "bn", "ur", "ne", "mr", "te", "ku"]
GROUP_ORDER = {
    "common": 0,
    "asian": 1,
    "southeast_asian": 2,
    "south_asian": 3,
    "european": 4,
    "middle_east": 5,
    "other": 6,
}
GROUPS = {
    "zh-CN": "common", "en": "common",
    "ja": "asian", "ko": "asian",
    "fr": "european", "de": "european", "es": "european",
    "ru": "european", "pt-BR": "european",
    "it": "european", "nl": "european", "pl": "european",
    "ar": "middle_east", "tr": "middle_east", "fa": "middle_east",
    "vi": "southeast_asian", "id": "southeast_asian", "ms": "southeast_asian", "th": "southeast_asian",
    "cs": "european", "sv": "european", "da": "european", "nb": "european",
    "uk": "european", "bg": "european", "el": "european",
    "hi": "south_asian", "he": "middle_east",
    "cy": "european", "et": "european", "eu": "european", "lv": "european",
    "kk": "asian",
    "ca": "european", "fi": "european", "hu": "european", "ro": "european",
    "sk": "european", "sl": "european", "sq": "european", "sr": "european",
    "lb": "european",
    "ku": "middle_east",
    "te": "south_asian",
    "mr": "south_asian",
    "ne": "south_asian",
    "ur": "south_asian",
    "bn": "south_asian",
}
TARGET_ORDER = {
    "zh-CN": ["en", "ja", "ko", "fr", "de", "es", "ru", "pt-BR", "ar", "it", "nl", "pl", "tr", "vi", "fa", "id", "ms", "cs", "sv", "da", "nb", "uk", "hi", "he", "th", "el", "bg", "cy", "et", "eu", "kk", "lv", "ca", "fi", "hu", "ro", "sk", "sl", "sq", "sr", "lb", "bn", "ur", "ne", "mr", "te", "ku"],
    "en": ["zh-CN", "fr", "de", "es", "ru", "pt-BR", "ar", "it", "nl", "pl", "tr", "vi", "fa", "id", "ms", "cs", "sv", "da", "nb", "uk", "hi", "he", "th", "el", "bg", "cy", "et", "eu", "kk", "lv", "ca", "fi", "hu", "ro", "sk", "sl", "sq", "sr", "lb", "bn", "ur", "ne", "mr", "te", "ku"],
}


def language_group(code: str) -> str:
    """返回语言分组；未知语言归入 other。"""
    return GROUPS.get(code, "other")


def source_priority(code: str) -> int:
    """返回源语言排序权重。"""
    try:
        return SOURCE_ORDER.index(code)
    except ValueError:
        return len(SOURCE_ORDER)


def target_priority(source: str, target: str) -> int:
    """返回指定源语言下的目标语言排序权重。"""
    order = TARGET_ORDER.get(source, [])
    try:
        return order.index(target)
    except ValueError:
        return len(order)
