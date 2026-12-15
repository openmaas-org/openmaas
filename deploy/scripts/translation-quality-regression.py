#!/usr/bin/env python3
"""翻译质量回归：记录语言方向/模型/质量状态/延迟/失败，计算参考相似度。

Fixtures: JSON array or {"cases": [...]}, each case:
  {"id": "zh-en-1", "source": "zh-CN", "target": "en",
   "text": "你好", "reference": "Hello", "trial": false}

用法：
  MAAS_BASE_URL=http://localhost:18080 python3 deploy/scripts/translation-quality-regression.py \
    --fixture quality/translation-cases.json --token "$MAAS_TOKEN" --out /tmp/translation-quality.json
"""

from __future__ import annotations

import argparse
import difflib
import json
import os
import time
from pathlib import Path
from typing import Any

import requests


def load_cases(path: Path) -> list[dict[str, Any]]:
    data = json.loads(path.read_text(encoding="utf-8"))
    cases = data.get("cases") if isinstance(data, dict) else data
    if not isinstance(cases, list) or not cases:
        raise SystemExit("fixture 必须是非空数组或 {\"cases\": [...]}")
    return cases


def data_of(payload: dict) -> dict:
    if payload.get("code") not in (0, None):
        raise RuntimeError(payload.get("message") or payload.get("code"))
    return payload.get("data") or {}


def request_headers(token: str) -> dict[str, str]:
    return {"Authorization": f"Bearer {token}"} if token else {}


def run_case(base: str, token: str, case: dict[str, Any], timeout: float) -> dict:
    started = time.perf_counter()
    try:
        response = requests.post(
            f"{base}/api/v1/translation/translate",
            headers=request_headers(token),
            json={
                "text": case["text"], "sourceLang": case["source"],
                "targetLang": case["target"], "mode": case.get("mode", "auto"),
                "allowFallback": False, "allowPivot": case.get("allowPivot", True),
            },
            timeout=timeout,
        )
        latency_ms = round((time.perf_counter() - started) * 1000)
        response.raise_for_status()
        result = data_of(response.json())
        reference = case.get("reference", "")
        similarity = (round(difflib.SequenceMatcher(
            None, reference, result.get("translatedText", "")).ratio(), 4)
            if reference else None)
        return {
            **case, "status": "ok", "latencyMs": latency_ms,
            "translatedText": result.get("translatedText"),
            "engine": result.get("engine"), "route": result.get("route"),
            "via": result.get("via"), "qualityStatus": result.get("qualityStatus"),
            "trial": case.get("trial"), "fallbackUsed": result.get("fallbackUsed"),
            "processingTimeMs": result.get("processingTimeMs"),
            "similarity": similarity,
            "ok": result.get("qualityStatus") != "disabled",
        }
    except Exception as exc:  # noqa: BLE001 - 回归报告保留失败明细
        return {**case, "status": "failed", "latencyMs": round(
            (time.perf_counter() - started) * 1000), "error": str(exc), "ok": False}


def main() -> int:
    parser = argparse.ArgumentParser()
    parser.add_argument("--fixture", required=True, type=Path)
    parser.add_argument("--out", type=Path)
    parser.add_argument("--token", default=os.getenv("MAAS_TOKEN", ""))
    parser.add_argument("--base-url", default=os.getenv("MAAS_BASE_URL", "http://localhost:18080"))
    parser.add_argument("--timeout", type=float, default=120.0)
    args = parser.parse_args()
    cases = load_cases(args.fixture)
    records = [run_case(args.base_url.rstrip("/"), args.token, case, args.timeout)
               for case in cases]
    ok = [item for item in records if item["ok"]]
    similarities = [item["similarity"] for item in ok if item["similarity"] is not None]
    latencies = sorted(item["latencyMs"] for item in records)
    report = {
        "kind": "translation", "total": len(records), "ok": len(ok),
        "failed": len(records) - len(ok),
        "failureRate": round((len(records) - len(ok)) / len(records), 4),
        "avgSimilarity": round(sum(similarities) / len(similarities), 4)
        if similarities else None,
        "p50LatencyMs": latencies[len(latencies) // 2] if latencies else None,
        "p95LatencyMs": latencies[min(len(latencies) - 1, int(len(latencies) * 0.95))]
        if latencies else None,
        "records": records,
    }
    text = json.dumps(report, ensure_ascii=False, indent=2)
    if args.out:
        args.out.parent.mkdir(parents=True, exist_ok=True)
        args.out.write_text(text + "\n", encoding="utf-8")
    print(text)
    return 0 if report["failureRate"] == 0 else 1


if __name__ == "__main__":
    raise SystemExit(main())
