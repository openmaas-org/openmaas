"""分句与排版保留。

翻译引擎只处理自然语言文本；换行、段落和句间空格由本模块保留，
避免翻译后把多段文本合并成一段。
"""

from __future__ import annotations

import re
from dataclasses import dataclass

# 中文标点可直接断句；英文标点需要空白/换行/结尾，避免拆开小数和域名。
# 第二个换行分支保留无标点段落。
_BOUNDARY = re.compile(
    r"(?<=[。！？；])(?:[ \t]*(?:\n+|$)|[ \t]+|(?=[^\s]))"
    r"|(?<=[.!?])(?:[ \t]*(?:\n+|$)|[ \t]+)"
    r"|[ \t]*\n+"
)


@dataclass(frozen=True)
class TextSegment:
    """待翻译文本及其后置分隔符；分隔符不送引擎。"""

    text: str
    separator: str


def split_segments(text: str, max_sentence_chars: int) -> list[TextSegment]:
    """按标点和换行分句，并保留句间分隔符。"""
    normalized = text.replace("\r\n", "\n").replace("\r", "\n").strip()
    if not normalized:
        return []
    segments: list[TextSegment] = []
    position = 0
    for match in _BOUNDARY.finditer(normalized):
        if match.start() < position:
            continue
        body = normalized[position:match.start()].strip()
        separator = normalized[match.start():match.end()]
        if not body:
            if segments and separator:
                previous = segments[-1]
                segments[-1] = TextSegment(previous.text, previous.separator + separator)
            position = match.end()
            continue
        _append_body(segments, body, separator, max_sentence_chars)
        position = match.end()
    tail = normalized[position:].strip()
    if tail:
        _append_body(segments, tail, "", max_sentence_chars)
    return segments


def split_sentences(text: str, max_sentence_chars: int) -> list[str]:
    """兼容旧调用：只返回待翻译文本，不返回分隔符。"""
    return [segment.text for segment in split_segments(text, max_sentence_chars)]


def _append_body(segments: list[TextSegment], body: str, separator: str,
                 max_sentence_chars: int) -> None:
    """追加文本；超长句硬切，分隔符只挂在最后一段。"""
    if len(body) <= max_sentence_chars:
        segments.append(TextSegment(body, separator))
        return
    chunks = [body[i:i + max_sentence_chars]
              for i in range(0, len(body), max_sentence_chars)]
    for index, chunk in enumerate(chunks):
        segments.append(TextSegment(chunk, separator if index == len(chunks) - 1 else ""))
