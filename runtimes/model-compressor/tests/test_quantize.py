# AI-MaaS - AI Model as a Service Platform
# Copyright (c) 2026 清如许 <solomonxu@163.com>
# SPDX-License-Identifier: Apache-2.0

"""校准文本提取单测：CSV 指令数据需合并 instruction/input/output。"""

from __future__ import annotations

import gzip

from model_compressor.quantize import _calib_files, _restore_source_tokenizer, _text_of


def test_text_field_wins() -> None:
    assert _text_of({"text": "原文", "instruction": "指令"}) == "原文"


def test_alpaca_row_merges_fields() -> None:
    row = {"instruction": "问题", "input": "补充", "output": "答案"}
    assert _text_of(row) == "问题\n补充\n答案"


def test_empty_fields_are_skipped() -> None:
    assert _text_of({"instruction": "问题", "input": "", "output": "答案"}) == "问题\n答案"


def test_gzip_calibration_is_decompressed(tmp_path) -> None:
    gz_path = tmp_path / "calib.jsonl.gz"
    with gzip.open(gz_path, "wt", encoding="utf-8") as fh:
        fh.write('{"text": "hello"}\n')

    files = _calib_files(tmp_path)

    assert [p.name for p in files] == ["calib.jsonl"]
    assert files[0].read_text(encoding="utf-8") == '{"text": "hello"}\n'


def test_restore_source_tokenizer_overwrites_generated_config(tmp_path) -> None:
    """源 tokenizer 配置应覆盖 save_pretrained 生成版本。"""
    source = tmp_path / "source"
    output = tmp_path / "output"
    source.mkdir()
    output.mkdir()
    (source / "tokenizer_config.json").write_text('{"tokenizer_class": "Qwen2Tokenizer"}')
    (source / "tokenizer.json").write_text('{"version": "1.0"}')
    (output / "tokenizer_config.json").write_text('{"extra_special_tokens": []}')

    _restore_source_tokenizer(source, output)

    assert (output / "tokenizer_config.json").read_text() == '{"tokenizer_class": "Qwen2Tokenizer"}'
    assert (output / "tokenizer.json").read_text() == '{"version": "1.0"}'
