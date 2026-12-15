#!/usr/bin/env python3
"""从 OPUS Moses zip 导出严格行号对齐的 JSONL 评测集。

关键规则：
- 两侧行数必须完全一致；
- 保留原始行号作为 id；
- 任一侧为空时跳过，但不压缩/不重排索引；
- 不重新分句，不改变原文。

示例：
  python3 deploy/scripts/export-opus-parallel.py \
    --zip /tmp/opencode/translation/opus/en-zh_CN.txt.zip \
    --source OpenSubtitles.en-zh_CN.en \
    --target OpenSubtitles.en-zh_CN.zh_CN \
    --output /tmp/en-zh.jsonl --limit 200
"""
from __future__ import annotations

import argparse
import json
import zipfile
from pathlib import Path


def export(zip_path: str, source_name: str, target_name: str,
           output: str, limit: int) -> tuple[int, int, int]:
    """导出对齐样本；返回（总行数、有效行数、输出行数）。"""
    total = valid = written = 0
    with zipfile.ZipFile(zip_path) as archive, open(output, "w", encoding="utf-8") as out:
        with archive.open(source_name) as src, archive.open(target_name) as tgt:
            for index, (src_line, tgt_line) in enumerate(zip(src, tgt)):
                source = src_line.decode("utf-8", "ignore").rstrip("\r\n")
                target = tgt_line.decode("utf-8", "ignore").rstrip("\r\n")
                total += 1
                if not source.strip() or not target.strip():
                    continue
                valid += 1
                if limit > 0 and written >= limit:
                    continue
                out.write(json.dumps({
                    "id": index,
                    "source": source,
                    "target": target,
                }, ensure_ascii=False) + "\n")
                written += 1
    # zipfile 的 zip() 会在较短一侧结束；再确认两侧行数。
    with zipfile.ZipFile(zip_path) as archive:
        src_count = sum(1 for _ in archive.open(source_name))
        tgt_count = sum(1 for _ in archive.open(target_name))
    if src_count != tgt_count:
        raise RuntimeError(f"行数不一致: {source_name}={src_count}, {target_name}={tgt_count}")
    return total, valid, written


def main() -> int:
    parser = argparse.ArgumentParser()
    parser.add_argument("--zip", required=True)
    parser.add_argument("--source", required=True)
    parser.add_argument("--target", required=True)
    parser.add_argument("--output", required=True)
    parser.add_argument("--limit", type=int, default=200)
    args = parser.parse_args()
    if args.limit < 0:
        parser.error("--limit 必须 >= 0")
    total, valid, written = export(
        args.zip, args.source, args.target, args.output, args.limit)
    print(f"[export-opus] total={total} valid={valid} written={written} output={Path(args.output)}")
    return 0


if __name__ == "__main__":
    raise SystemExit(main())
