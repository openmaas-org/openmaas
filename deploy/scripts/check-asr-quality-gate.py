#!/usr/bin/env python3
"""ASR 质量门禁：从回归报告按语言检查样本量、检测准确率、CER/WER 与失败率。"""

from __future__ import annotations

import argparse
import json
from collections import defaultdict
from pathlib import Path


def average(values: list[float]) -> float | None:
    return round(sum(values) / len(values), 4) if values else None


def main() -> int:
    parser = argparse.ArgumentParser()
    parser.add_argument("--report", required=True, type=Path)
    parser.add_argument("--min-samples", type=int, default=10)
    parser.add_argument("--min-language-accuracy", type=float, default=0.8)
    parser.add_argument("--max-cer", type=float, default=0.25)
    parser.add_argument("--max-wer", type=float, default=0.35)
    parser.add_argument("--max-failure-rate", type=float, default=0.1)
    args = parser.parse_args()
    report = json.loads(args.report.read_text(encoding="utf-8"))
    grouped: dict[str, list[dict]] = defaultdict(list)
    for item in report.get("records", []):
        expected = str(item.get("expectedLanguage") or "").strip()
        if expected:
            grouped[expected].append(item)

    failures: list[str] = []
    summary: dict[str, dict] = {}
    for language, items in sorted(grouped.items()):
        ok = [item for item in items if item.get("status") == "succeeded"]
        failure_rate = round((len(items) - len(ok)) / len(items), 4)
        accuracy = round(sum(1 for item in ok if item.get("languageMatch")) / len(ok), 4) \
            if ok else 0.0
        cer = average([item["cer"] for item in ok if item.get("cer") is not None])
        wer = average([item["wer"] for item in ok if item.get("wer") is not None])
        row = {
            "samples": len(items), "failureRate": failure_rate,
            "languageAccuracy": accuracy, "cer": cer, "wer": wer,
        }
        summary[language] = row
        reasons: list[str] = []
        if len(items) < args.min_samples:
            reasons.append(f"samples<{args.min_samples}")
        if failure_rate > args.max_failure_rate:
            reasons.append(f"failureRate>{args.max_failure_rate}")
        if accuracy < args.min_language_accuracy:
            reasons.append(f"languageAccuracy<{args.min_language_accuracy}")
        if cer is not None and cer > args.max_cer:
            reasons.append(f"cer>{args.max_cer}")
        if wer is not None and wer > args.max_wer:
            reasons.append(f"wer>{args.max_wer}")
        if reasons:
            failures.append(f"{language}: {', '.join(reasons)}")

    result = {"ok": not failures, "languages": summary, "failures": failures}
    print(json.dumps(result, ensure_ascii=False, indent=2))
    return 0 if not failures else 1


if __name__ == "__main__":
    raise SystemExit(main())
