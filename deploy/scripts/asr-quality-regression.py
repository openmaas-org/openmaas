#!/usr/bin/env python3
"""ASR 质量回归：上传固定音频并记录语言/置信度/延迟/失败。

Fixtures: JSON array or {"cases": [...]}, each case:
  {"id": "zh-1", "audio": "/abs/a.wav", "language": "auto",
   "expectedLanguage": "zh", "reference": "参考文本", "trial": false}

用法：
  MAAS_BASE_URL=http://localhost:18080 python3 deploy/scripts/asr-quality-regression.py \
    --fixture quality/asr-cases.json --token "$MAAS_TOKEN" --out /tmp/asr-quality.json
"""

from __future__ import annotations

import argparse
import json
import os
import time
from pathlib import Path
from typing import Any

import requests

TERMINAL = {"succeeded", "failed", "cancelled"}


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


def normalize(text: str) -> str:
    return "".join(ch for ch in (text or "").lower() if ch.isalnum())


def edit_distance(left: str, right: str) -> int:
    row = list(range(len(right) + 1))
    for i, a in enumerate(left, 1):
        nxt = [i]
        for j, b in enumerate(right, 1):
            nxt.append(min(nxt[-1] + 1, row[j] + 1, row[j - 1] + (a != b)))
        row = nxt
    return row[-1]


def char_error_rate(reference: str, hypothesis: str) -> float | None:
    ref = normalize(reference)
    if not ref:
        return None
    return round(edit_distance(ref, normalize(hypothesis)) / len(ref), 4)


def word_error_rate(reference: str, hypothesis: str) -> float | None:
    ref = (reference or "").split()
    if not ref:
        return None
    hyp = (hypothesis or "").split()
    distances = [[0] * (len(hyp) + 1) for _ in range(len(ref) + 1)]
    for i in range(len(ref) + 1):
        distances[i][0] = i
    for j in range(len(hyp) + 1):
        distances[0][j] = j
    for i, a in enumerate(ref, 1):
        for j, b in enumerate(hyp, 1):
            distances[i][j] = min(
                distances[i - 1][j] + 1,
                distances[i][j - 1] + 1,
                distances[i - 1][j - 1] + (a != b),
            )
    return round(distances[-1][-1] / len(ref), 4)


def request_headers(token: str) -> dict[str, str]:
    return {"Authorization": f"Bearer {token}"} if token else {}


def run_case(base: str, token: str, case: dict[str, Any], timeout: float) -> dict:
    path = Path(case["audio"])
    if not path.is_file():
        return {**case, "status": "fixture_missing", "ok": False}
    started = time.perf_counter()
    try:
        return _run_upload(base, token, case, path, timeout, started)
    except Exception as exc:  # noqa: BLE001 - 回归报告保留失败明细
        return {**case, "status": "failed", "latencyMs": round(
            (time.perf_counter() - started) * 1000), "error": str(exc), "ok": False}


def _run_upload(base: str, token: str, case: dict[str, Any], path: Path,
                timeout: float, started: float) -> dict:
    with path.open("rb") as audio:
        response = requests.post(
            f"{base}/api/v1/speech/asr/jobs",
            headers=request_headers(token),
            files={"file": (path.name, audio, "application/octet-stream")},
            data={"language": case.get("language", "auto"), "source": "center"},
            timeout=timeout,
        )
    response.raise_for_status()
    job = data_of(response.json())
    job_id = job.get("jobId") or job.get("id")
    deadline = time.monotonic() + timeout
    while job.get("status") not in TERMINAL and time.monotonic() < deadline:
        time.sleep(1.0)
        poll = requests.get(f"{base}/api/v1/speech/jobs/{job_id}",
                            headers=request_headers(token), timeout=timeout)
        poll.raise_for_status()
        job = data_of(poll.json())
    latency_ms = round((time.perf_counter() - started) * 1000)
    result = job.get("result") or {}
    detected = result.get("detectedLanguage") or ""
    expected = str(case.get("expectedLanguage") or "").lower()
    detected_match = bool(expected) and detected.lower().startswith(expected.replace("_", "-")[:2])
    return {
        "id": case.get("id"), "language": case.get("language", "auto"),
        "expectedLanguage": expected, "detectedLanguage": detected,
        "detectedLanguageProbability": result.get("detectedLanguageProbability"),
        "engine": job.get("engine") or case.get("engine"), "trial": case.get("trial"),
        "status": job.get("status"), "latencyMs": latency_ms,
        "errorCode": (job.get("error") or {}).get("code"),
        "transcript": result.get("transcript"),
        "reference": case.get("reference"),
        "cer": char_error_rate(case.get("reference", ""), result.get("transcript", "")),
        "wer": word_error_rate(case.get("reference", ""), result.get("transcript", "")),
        "languageMatch": detected_match,
        "ok": job.get("status") == "succeeded" and (not expected or detected_match),
    }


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
    succeeded = [item for item in records if item["status"] == "succeeded"]
    matches = [item for item in succeeded if item["languageMatch"]]
    cerrs = [item["cer"] for item in succeeded if item["cer"] is not None]
    werrs = [item["wer"] for item in succeeded if item["wer"] is not None]
    report = {
        "kind": "asr", "total": len(records), "succeeded": len(succeeded),
        "failed": len(records) - len(succeeded),
        "failureRate": round((len(records) - len(succeeded)) / len(records), 4),
        "languageAccuracy": round(len(matches) / len(succeeded), 4) if succeeded else None,
        "avgCer": round(sum(cerrs) / len(cerrs), 4) if cerrs else None,
        "avgWer": round(sum(werrs) / len(werrs), 4) if werrs else None,
        "p50LatencyMs": None, "p95LatencyMs": None, "records": records,
    }
    latencies = sorted(item["latencyMs"] for item in records)
    if latencies:
        report["p50LatencyMs"] = latencies[len(latencies) // 2]
        report["p95LatencyMs"] = latencies[min(len(latencies) - 1, int(len(latencies) * 0.95))]
    text = json.dumps(report, ensure_ascii=False, indent=2)
    if args.out:
        args.out.parent.mkdir(parents=True, exist_ok=True)
        args.out.write_text(text + "\n", encoding="utf-8")
    print(text)
    return 0 if report["failureRate"] == 0 else 1


if __name__ == "__main__":
    raise SystemExit(main())
