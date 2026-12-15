#!/usr/bin/env python3
"""导入压缩质量快照：G0 tracker / 公开金标 / Judge 校准。

用法：
  MAAS_TOKEN=<jwt> python3 deploy/scripts/import-compress-quality.py \
    --api http://localhost:18080 --profile D-029
"""
from __future__ import annotations

import argparse
import json
import os
import re
import time
import urllib.error
import urllib.request
from pathlib import Path

ROOT = Path(__file__).resolve().parents[2]
REPORTS = ROOT / "docs/plan/compress/phase0/reports"
TRACKER = ROOT / "docs/plan/compress/phase0/12-g0-execution-tracker.md"
GOLDEN = REPORTS / "public-golden-eval-2026-11-03.json"
JUDGE = REPORTS / "judge-calibration-summary-2026-11-02.json"

GATE_CONDITIONS = {
    "G0-B5": ["业务签字待补"],
}


GATE_META = {
    "G0-B1": ("G0.CALIBRATION", "calibration", "model_comparison", "模型对比/校准证据"),
    "G0-B2": ("G0.DATA_PRIVACY", "data_governance", "pii_scan", "数据隐私扫描"),
    "G0-B3": ("G0.RUNTIME_PREFLIGHT", "runtime", "quantization_preflight", "量化预检"),
    "G0-B4": ("G0.RTO", "availability", "recovery_time", "RTO 实测"),
    "G0-B5": ("G0.QUALITY_BENCHMARK", "quality", "benchmark_non_inferiority", "公开基准质量门禁"),
    "G0-B6": ("G0.E2E", "integration", "e2e_smoke", "端到端集成验证"),
}


def read_json(path: Path) -> dict:
    return json.loads(path.read_text(encoding="utf-8"))


def post(api: str, token: str, body: dict, internal: bool = False) -> dict:
    path = "/internal/compress-quality/import" if internal else "/api/v1/compress-quality/import"
    headers = {"Content-Type": "application/json"}
    if internal:
        headers["X-Internal-Token"] = token
    else:
        headers["Authorization"] = f"Bearer {token}"
    req = urllib.request.Request(
        f"{api.rstrip('/')}{path}",
        data=json.dumps(body, ensure_ascii=False).encode("utf-8"),
        headers=headers,
        method="POST",
    )
    with urllib.request.urlopen(req, timeout=30) as resp:
        return json.loads(resp.read().decode("utf-8"))


def normalize_status(raw: str) -> tuple[str, list[str]]:
    conditions: list[str] = []
    text = raw.strip()
    for item in re.findall(r"（([^）]+)）", text):
        conditions.append(item)
    text = re.sub(r"（[^）]+）", "", text).strip()
    if text.startswith("deferred"):
        return "deferred", conditions
    if text.startswith("done"):
        return ("conditional" if conditions and "条件" in conditions[0] else "done"), conditions
    if "blocked" in text:
        return "blocked", conditions
    if "in_progress" in text:
        return "in_progress", conditions
    return text or "not_started", conditions


def parse_gate(profile: str) -> dict:
    items = []
    for line in TRACKER.read_text(encoding="utf-8").splitlines():
        if not line.startswith("| G0-B"):
            continue
        cols = [c.strip() for c in line.strip().strip("|").split("|")]
        if len(cols) < 7:
            continue
        legacy, title, owner, _start, due, raw_status, evidence = cols[:7]
        code, category, check_kind, generic_title = GATE_META.get(
            legacy, (legacy, "unknown", "unknown", title))
        status, conditions = normalize_status(raw_status)
        if legacy in GATE_CONDITIONS:
            conditions = GATE_CONDITIONS[legacy]
        items.append({
            "code": code,
            "legacy_code": legacy,
            "category": category,
            "check_kind": check_kind,
            "title": generic_title,
            "status": status,
            "required": True,
            "owner_role": owner,
            "due_at": due,
            "conditions": conditions,
            "profile_ref": profile,
            "evidence": [{"type": "summary", "summary": evidence}],
        })
    return {"gate_items": items, "profile_ref": profile}


def metric(key: str, data: dict, candidate_key: str, margin: float) -> dict:
    ci = data.get("ci95") or [None, None]
    return {
        "benchmark_key": key,
        "n": data.get("n"),
        "required_n": data.get("required_n"),
        "baseline": data.get("base_accuracy"),
        "candidate": data.get(candidate_key),
        "diff": data.get("diff"),
        "ci_low": ci[0],
        "ci_high": ci[1],
        "p01": data.get("p01"),
        "p10": data.get("p10"),
        "p_d": data.get("p_d"),
        "margin": margin,
        "verdict": "pass" if ci[1] is not None and ci[1] <= margin else "fail",
        "reason": data.get("reason"),
    }


def golden_reports(profile: str) -> list[dict]:
    d = read_json(GOLDEN)
    out = []
    # D-029: GPTQ bilingual Wikipedia，3% / 5%
    g = d["gptq_bilingual_wiki"]
    out.append(report("artifact", g["artifact"], "golden", profile,
                      "conditional_pass", GOLDEN, {
                          "artifact_id": g["artifact"],
                          "quantization": "GPTQ W4A16",
                          "calibration": g["calibration"],
                          "profile_ref": profile,
                          "metrics": [
                              metric("MMLU", g["mmlu"], "gptq_accuracy", 0.03),
                              metric("C-Eval", g["ceval"], "gptq_accuracy", 0.05),
                          ],
                          "conclusion": d.get("gate_result"),
                          "next_options": d.get("next_options", []),
                      }))
    # Legacy 2%: AWQ OASST1
    out.append(report("artifact", d["model"]["awq_artifact"], "golden", "LEGACY-2PCT",
                      "fail", GOLDEN, {
                          "artifact_id": d["model"]["awq_artifact"],
                          "quantization": "AWQ W4A16",
                          "calibration": d["model"]["awq_calibration"],
                          "profile_ref": "LEGACY-2PCT",
                          "metrics": [
                              metric("MMLU", d["mmlu"], "awq_accuracy", 0.02),
                              metric("GSM8K", d["gsm8k"], "awq_accuracy", 0.02),
                              metric("C-Eval", d["ceval"], "awq_accuracy", 0.02),
                          ],
                          "conclusion": d.get("status"),
                      }))
    # Legacy 2%: GPTQ OASST1
    g2 = d["gptq"]
    out.append(report("artifact", g2["artifact"], "golden", "LEGACY-2PCT",
                      "fail", GOLDEN, {
                          "artifact_id": g2["artifact"],
                          "quantization": "GPTQ W4A16",
                          "calibration": g2["calibration"],
                          "profile_ref": "LEGACY-2PCT",
                          "metrics": [
                              metric("MMLU", g2["mmlu"], "gptq_accuracy", 0.02),
                              metric("C-Eval", g2["ceval"], "gptq_accuracy", 0.02),
                          ],
                          "conclusion": d.get("status"),
                      }))
    return out


def report(scope_type: str, scope_id, report_type: str, profile: str, status: str,
           source: Path, payload: dict) -> dict:
    return {
        "scopeType": scope_type,
        "scopeId": int(scope_id) if scope_id is not None else None,
        "reportType": report_type,
        "profileRef": profile,
        "status": status,
        "schemaVersion": "1.0.0",
        "sourceUri": str(source.relative_to(ROOT)),
        "payload": payload,
    }


def judge_report(profile: str) -> dict:
    d = read_json(JUDGE)
    judges = [
        {
            "name": "Token-F1 (0.06)",
            "accuracy": d["token_f1_judge"]["agreement_rate"],
            "fail_recall": "1/14",
            "false_pass": None,
            "accepted": d["token_f1_judge"]["accepted"],
            "reason": d["token_f1_judge"]["reason"],
        },
        {
            "name": "同族 LLM (base)",
            "accuracy": d["same_family_llm_judge"]["base"]["accuracy"],
            "fail_recall": d["same_family_llm_judge"]["base"]["fail_recall"],
            "false_fail": d["same_family_llm_judge"]["base"]["false_fail"],
            "accepted": d["same_family_llm_judge"]["accepted"],
            "reason": d["same_family_llm_judge"]["reason"],
        },
        {
            "name": "同族 LLM (awq)",
            "accuracy": d["same_family_llm_judge"]["awq"]["accuracy"],
            "fail_recall": d["same_family_llm_judge"]["awq"]["fail_recall"],
            "false_fail": d["same_family_llm_judge"]["awq"]["false_fail"],
            "accepted": d["same_family_llm_judge"]["accepted"],
            "reason": d["same_family_llm_judge"]["reason"],
        },
        {
            "name": "DeepSeek-Coder-1.3B (base)",
            "accuracy": d["independent_judge_deepseek_coder_1_3b"]["base"]["accuracy"],
            "fail_recall": d["independent_judge_deepseek_coder_1_3b"]["base"]["fail_recall"],
            "false_pass": d["independent_judge_deepseek_coder_1_3b"]["base"]["false_pass"],
            "false_fail": d["independent_judge_deepseek_coder_1_3b"]["base"]["false_fail"],
            "accepted": d["independent_judge_deepseek_coder_1_3b"]["accepted"],
            "reason": d["independent_judge_deepseek_coder_1_3b"]["reason"],
        },
        {
            "name": "Qwen2.5-14B (lenient, base)",
            "accuracy": d["independent_judge_qwen25_14b"]["lenient_prompt"]["base"]["accuracy"],
            "fail_recall": d["independent_judge_qwen25_14b"]["lenient_prompt"]["base"]["fail_recall"],
            "false_fail": d["independent_judge_qwen25_14b"]["lenient_prompt"]["base"]["false_fail"],
            "accepted": d["independent_judge_qwen25_14b"]["lenient_prompt"]["accepted"],
            "reason": d["independent_judge_qwen25_14b"]["reason"],
        },
    ]
    payload = {
        "profile_ref": profile,
        "total": d.get("total"),
        "valid": d.get("valid"),
        "skip": d.get("skip"),
        "p_d": d.get("p_d"),
        "mcnemar_n": d.get("mcnemar_n"),
        "margin": d.get("margin"),
        "judges": judges,
        "threshold_scan": d.get("token_f1_threshold_scan"),
        "conclusion": "当前无合格 judge，需人工兜底",
        "source_file": d.get("source_file"),
    }
    return report("global", None, "judge", profile, "reviewed", JUDGE, payload)


def main() -> None:
    parser = argparse.ArgumentParser()
    parser.add_argument("--api", default=os.getenv("MAAS_URL", "http://localhost:18080"))
    parser.add_argument("--token", default=os.getenv("MAAS_TOKEN", os.getenv("MAAS_INTERNAL_TOKEN", "")))
    parser.add_argument("--internal", action="store_true",
                        help="走 /internal/compress-quality/import + X-Internal-Token")
    parser.add_argument("--profile", default="D-029")
    parser.add_argument("--dry-run", action="store_true")
    parser.add_argument("--watch", action="store_true", help="持续轮询源文件并幂等导入")
    parser.add_argument("--interval", type=int, default=300, help="watch 间隔秒")
    args = parser.parse_args()

    if args.dry_run:
        gate = report("global", None, "gate", args.profile, "tracked", TRACKER,
                      parse_gate(args.profile))
        reports = [gate] + golden_reports(args.profile) + [judge_report(args.profile)]
        print(json.dumps(reports, ensure_ascii=False, indent=2))
        return
    if not args.token:
        raise SystemExit("token 为空；请提供管理员 JWT 或 MAAS_INTERNAL_TOKEN")

    def run_once() -> None:
        gate = report("global", None, "gate", args.profile, "tracked", TRACKER,
                      parse_gate(args.profile))
        reports = [gate] + golden_reports(args.profile) + [judge_report(args.profile)]
        for body in reports:
            result = post(args.api, args.token, body, args.internal)
            print(f"OK {body['reportType']} scope={body['scopeId']} id={result.get('data', {}).get('id')}")

    while True:
        try:
            run_once()
        except urllib.error.HTTPError as exc:
            print(f"FAIL HTTP {exc.code}: {exc.read().decode()[:300]}")
            if not args.watch:
                raise
        except Exception as exc:  # noqa: BLE001
            print(f"FAIL {exc}")
            if not args.watch:
                raise
        if not args.watch:
            break
        time.sleep(max(30, args.interval))


if __name__ == "__main__":
    main()
