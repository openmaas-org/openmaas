"""语言代码规范化与展示名称。"""

from __future__ import annotations

from dataclasses import dataclass

# 首批目标语种；内部统一使用 BCP-47 风格代码。
LANGUAGES: dict[str, str] = {
    "en": "English",
    "zh-CN": "简体中文",
    "es": "Español",
    "fr": "Français",
    "de": "Deutsch",
    "ja": "日本語",
    "pt-BR": "Português (Brasil)",
    "ru": "Русский",
    "ar": "العربية",
    "ko": "한국어",
    "it": "Italiano",
    "nl": "Nederlands",
    "pl": "Polski",
    "tr": "Türkçe",
    "vi": "Tiếng Việt",
    "fa": "فارسی",
    "id": "Bahasa Indonesia",
    "ms": "Bahasa Melayu",
    "cs": "Čeština",
    "sv": "Svenska",
    "da": "Dansk",
    "nb": "Norsk Bokmål",
    "uk": "Українська",
    "hi": "हिन्दी",
    "he": "עברית",
    "th": "ไทย",
    "el": "Ελληνικά",
    "bg": "Български",
    "cy": "Cymraeg",
    "et": "Eesti",
    "eu": "Euskara",
    "kk": "Қазақша",
    "lv": "Latviešu",
    "ca": "Català",
    "fi": "Suomi",
    "hu": "Magyar",
    "ro": "Română",
    "sk": "Slovenčina",
    "sl": "Slovenščina",
    "sq": "Shqip",
    "sr": "Српски / Srpski",
    "lb": "Lëtzebuergesch",
    "ku": "Kurdî",
    "te": "తెలుగు",
    "mr": "मराठी",
    "ne": "नेपाली",
    "ur": "اردو",
    "bn": "বাংলা",
}

_ALIASES = {
    "zh": "zh-CN",
    "zh_cn": "zh-CN",
    "zh-hans": "zh-CN",
    "zh-cn": "zh-CN",
    "pt": "pt-BR",
    "pt_br": "pt-BR",
    "pt-br": "pt-BR",
    "en-us": "en",
    "en-gb": "en",
    "fr-fr": "fr",
    "fr-ca": "fr",
    "ru-ru": "ru",
    "ja-jp": "ja",
    "ko-kr": "ko",
    "it-it": "it",
    "nl-nl": "nl",
    "pl-pl": "pl",
    "tr-tr": "tr",
    "vi-vn": "vi",
    "fa-ir": "fa",
    "id-id": "id",
    "ms-my": "ms",
    "cs-cz": "cs",
    "sv-se": "sv",
    "da-dk": "da",
    "nb-no": "nb",
    "uk-ua": "uk",
    "hi-in": "hi",
    "he-il": "he",
    "th-th": "th",
    "el-gr": "el",
    "bg-bg": "bg",
    "cy-gb": "cy",
    "et-ee": "et",
    "eu-es": "eu",
    "kk-kz": "kk",
    "lv-lv": "lv",
    "ku-tr": "ku",
    "te-in": "te",
    "mr-in": "mr",
    "ne-np": "ne",
    "ur-pk": "ur",
    "bn-bd": "bn",
    "ca-es": "ca",
    "fi-fi": "fi",
    "hu-hu": "hu",
    "ro-ro": "ro",
    "sk-sk": "sk",
    "sl-si": "sl",
    "sq-al": "sq",
    "sr-rs": "sr",
    "sr-latn": "sr",
    "sr-cyrl": "sr",
    "lb-lu": "lb",
}


def canonical_language(code: str) -> str | None:
    """把常见别名规范化；不支持时返回 None。"""
    if not code:
        return None
    normalized = code.strip().replace("_", "-").lower()
    normalized = _ALIASES.get(normalized, normalized).lower()
    for key in LANGUAGES:
        if key.lower() == normalized:
            return key
    return None


def language_name(code: str) -> str:
    """语言展示名。"""
    return LANGUAGES.get(code, code)


@dataclass(frozen=True)
class LanguageVersion:
    """语言列表响应项。"""

    code: str
    name: str
