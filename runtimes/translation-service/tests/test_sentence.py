"""分句测试。"""

from translation_service.sentence import split_segments, split_sentences


def test_split_sentences_keeps_punctuation() -> None:
    parts = split_sentences("Hello world. How are you?\nFine!", 100)
    assert parts == ["Hello world.", "How are you?", "Fine!"]


def test_split_long_sentence() -> None:
    parts = split_sentences("abcdefghij", 3)
    assert parts == ["abc", "def", "ghi", "j"]


def test_chinese_semicolon_and_question() -> None:
    parts = split_sentences("试试建设路小吃街，晚上很热闹；玉林片区更生活化。你更想撸串吗？", 100)
    assert parts == ["试试建设路小吃街，晚上很热闹；", "玉林片区更生活化。", "你更想撸串吗？"]


def test_empty_text() -> None:
    assert split_sentences(" \n ", 100) == []


def test_split_segments_preserves_paragraphs_and_lists() -> None:
    segments = split_segments("First.\n\n- One.\n- Two.", 100)
    assert [item.text for item in segments] == ["First.", "- One.", "- Two."]
    assert [item.separator for item in segments] == ["\n\n", "\n", ""]


def test_split_segments_does_not_split_decimal() -> None:
    segments = split_segments("Pi is 3.14. Next.", 100)
    assert [item.text for item in segments] == ["Pi is 3.14.", "Next."]
