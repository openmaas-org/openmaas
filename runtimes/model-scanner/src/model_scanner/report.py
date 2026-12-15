# AI-MaaS - AI Model as a Service Platform
# Copyright (c) 2026 清如许 <solomonxu@163.com>
# SPDX-License-Identifier: Apache-2.0

"""扫描报告组装（对齐 docs/protocol/runtime/model-asset.schema.json）。"""

from __future__ import annotations

import re
from datetime import datetime, timezone

from model_scanner.verify import CheckResult
from model_scanner.variants import VariantFiles, format_of, normalize_variant

_TOOL = "model-scanner"
_TOOL_VERSION = "0.1.0"
_REPORT_VERSION = "1.4"


def build_variant_report(*, tenant_id: int, model_id: int, revision: str, vf: VariantFiles,
                         storage_prefix: str, status: str, disposition: str, checks: list[CheckResult],
                         statuses: dict[str, str], hashes: dict[str, str | None],
                         sizes: dict[str, int], architecture: dict, quantization: dict, license_info: dict,
                         compatibility: dict, attempts: int, duration_ms: int,
                         security: dict | None = None, task_id: str | None = None,
                         runtime: dict | None = None, formats: dict[str, str] | None = None) -> dict:
    """组装单个变体的资产报告。"""
    formats = formats or {}
    files = []
    for rel in sorted(set(vf.files) | set(vf.shared)):
        files.append({
            "path": rel,
            "size": sizes.get(rel, 0),
            "format": formats.get(rel) or format_of(rel),
            "sha256": hashes.get(rel),
            "sourceHashType": "manifest" if hashes.get(rel) else None,
            "status": statuses.get(rel, "unknown"),
        })
    checks_dict = [c.to_dict() for c in checks]
    errors = [c for c in checks_dict if not c["ok"]]
    warnings = [c for c in checks_dict if c["ok"] and c.get("severity") == "warn"]
    security = security or {"level": "skipped", "scanners": [], "sandbox": "unavailable"}
    reasons = build_reasons(status=status, disposition=disposition, checks=checks,
                            security=security, license_info=license_info)
    return {
        "reportVersion": _REPORT_VERSION,
        "taskId": task_id,
        "variantKey": {"tenantId": tenant_id, "modelId": model_id,
                       "revision": revision, "variant": vf.variant},
        "normalizedId": normalized_variant_id(vf, formats, quantization),
        "role": getattr(vf, "role", "model"),
        "roleSource": getattr(vf, "role_source", "default"),
        "storagePrefix": storage_prefix,
        "status": status,
        "disposition": disposition,
        "files": files,
        "checks": checks_dict,
        "errors": errors,
        "warnings": warnings,
        "error": summarize_error(checks),
        "reasons": reasons,
        "primaryReason": primary_reason(reasons),
        "security": security,
        "architecture": architecture,
        "quantization": quantization,
        "license": license_info,
        "compatibility": compatibility,
        "meta": {"toolVersions": {_TOOL: _TOOL_VERSION}, "durationMs": duration_ms,
                 "attempt": attempts, "taskId": task_id,
                 "runtime": runtime or {},
                 "generatedAt": datetime.now(timezone.utc).isoformat(),
                 "finishedAt": datetime.now(timezone.utc).isoformat()},
    }


# 精度别名 → 归一化 token
_PRECISION_ALIASES = {
    "f16": "float16", "fp16": "float16", "float16": "float16", "half": "float16",
    "bf16": "bfloat16", "bfloat16": "bfloat16",
    "f32": "float32", "fp32": "float32", "float32": "float32",
    "f64": "float64", "float64": "float64",
    "fp8": "float8", "float8": "float8", "e4m3": "float8", "e5m2": "float8",
    "i8": "int8", "int8": "int8", "u8": "uint8", "uint8": "uint8",
    "i4": "int4", "int4": "int4",
}

# 归一化 token 清洗（保留小写字母数字与下划线）
_NORM_TOKEN = re.compile(r"[^a-z0-9]+")


def _token(value: str) -> str:
    return _NORM_TOKEN.sub("_", str(value).strip().lower()).strip("_")


def normalized_variant_id(vf: VariantFiles, formats: dict[str, str],
                          quantization: dict) -> str:
    """生成展示用归一化 ID（``{format}-{quant}``），不改主键 ``variant``。

    如 ``gguf-q4_k_m`` / ``safetensors-float16`` / ``awq-int4``。
    """
    quant = quantization or {}
    algorithm = _token(quant.get("algorithm") or "")
    token = None
    if quant.get("ggufType"):
        token = _token(quant["ggufType"])
    elif quant.get("precision"):
        raw = _token(str(quant["precision"])).removeprefix("torch_")
        token = _PRECISION_ALIASES.get(raw, raw)
    elif quant.get("bits"):
        token = f"int{quant['bits']}"

    fmt = None
    if algorithm in ("awq", "gptq"):
        fmt = algorithm
    else:
        for rel in sorted(vf.weights):
            f = formats.get(rel) or format_of(rel)
            if f and f != "other":
                fmt = f
                break

    # GGUF 缺少 general.file_type 时，用变体名（由文件名推断的量化名）兜底
    variant_token = _token(vf.variant)
    if token is None and fmt == "gguf" and variant_token not in ("default", "gguf", ""):
        token = variant_token

    parts = [p for p in (fmt, token) if p]
    return "-".join(parts) if parts else normalize_variant(vf.variant)


# 非 ready 原因严重度排序（primaryReason 取最高）
_SEVERITY_ORDER = {"error": 0, "high": 1, "warn": 2, "medium": 3, "low": 4, "info": 5}


def build_reasons(*, status: str, disposition: str, checks: list[CheckResult],
                  security: dict, license_info: dict) -> list[dict]:
    """聚合变体的具体原因（code/severity/message/source），供前端判断与 ack/reject。"""
    reasons: list[dict] = []
    for c in checks:
        if not c.ok:
            reasons.append({"code": c.reason_code or "scan_check_failed",
                            "severity": c.severity or "error",
                            "message": c.detail, "source": "check", "tool": c.tool})
        elif c.severity == "warn":
            reasons.append({"code": c.reason_code or "scan_check_warn",
                            "severity": "warn", "message": c.detail,
                            "source": "check", "tool": c.tool})
    level = str(security.get("level") or "")
    if level in ("risk", "warn"):
        want = {"high", "critical"} if level == "risk" else {"medium"}
        risk = [f for s in (security.get("scanners") or [])
                for f in (s.get("findings") or [])
                if str(f.get("severity")) in want]
        if risk:
            for f in risk[:10]:
                reasons.append({"code": "security_risk",
                                "severity": str(f.get("severity") or "high"),
                                "message": str(f.get("message") or "恶意扫描发现风险项"),
                                "source": "security", "path": f.get("path")})
        elif level == "risk":
            reasons.append({"code": "security_risk", "severity": "high",
                            "message": "恶意扫描发现风险项", "source": "security"})
    if security.get("depthLimited"):
        reasons.append({"code": "security_depth_limited", "severity": "warn",
                        "message": security.get("depthNote") or "已跳过深度恶意扫描（文件过大）",
                        "source": "security"})
    if status in ("warn", "blocked") and (license_info or {}).get("status") == "warn":
        reasons.append({"code": "license_undeclared", "severity": "warn",
                        "message": (license_info or {}).get("evidence") or "未发现许可声明",
                        "source": "license"})
    return reasons


def primary_reason(reasons: list[dict]) -> dict | None:
    """取严重度最高的原因作为主原因。"""
    if not reasons:
        return None
    return sorted(reasons, key=lambda r: _SEVERITY_ORDER.get(str(r.get("severity")), 9))[0]


def summarize_error(checks: list[CheckResult]) -> dict | None:
    """把失败检查项汇总为结构化错误（供前端展示与后端 error_message）。"""
    fails = [c for c in checks if not c.ok]
    if not fails:
        return None
    first = fails[0]
    return {"code": first.reason_code or "scan_check_failed",
            "message": first.detail,
            "tool": first.tool,
            "toolVersion": first.tool_version,
            "count": len(fails)}


def build_failed_variant_report(*, tenant_id: int, model_id: int, revision: str, variant: str,
                                storage_prefix: str, error: dict,
                                task_id: str | None = None, runtime: dict | None = None) -> dict:
    """变体执行异常（未产出校验结果）时的失败报告，保证聚合与落库完整。"""
    reason = {"code": error.get("code") or "scan_variant_error", "severity": "error",
              "message": error.get("message"), "source": "variant"}
    return {
        "reportVersion": _REPORT_VERSION,
        "taskId": task_id,
        "variantKey": {"tenantId": tenant_id, "modelId": model_id,
                       "revision": revision, "variant": variant},
        "storagePrefix": storage_prefix,
        "status": "failed",
        "disposition": "block",
        "files": [],
        "checks": [],
        "errors": [error],
        "warnings": [],
        "error": error,
        "reasons": [reason],
        "primaryReason": reason,
        "security": {"level": "skipped", "scanners": [], "sandbox": "unavailable"},
        "architecture": {},
        "quantization": {},
        "license": {"status": "warn"},
        "compatibility": {},
        "meta": {"toolVersions": {_TOOL: _TOOL_VERSION}, "taskId": task_id,
                 "runtime": runtime or {},
                 "generatedAt": datetime.now(timezone.utc).isoformat(),
                 "finishedAt": datetime.now(timezone.utc).isoformat()},
    }


def summarize(*, tenant_id: int, model_id: int, revision: str, entries: list[dict],
              duration_ms: int, cleaned_files: int | None = None,
              task_id: str | None = None) -> dict:
    """组装聚合索引：``{"variants": [ {..report.., variant, reportUri} ]}``。

    聚合索引不参与 schema 校验，仅供后端一次性回填变体。
    """
    summary = {"total": len(entries), "ready": 0, "warn": 0, "failed": 0,
               "quarantined": 0, "blocked": 0, "abandoned": 0}
    for entry in entries:
        st = str(entry.get("status") or "")
        if st in summary:
            summary[st] += 1
    return {
        "reportVersion": _REPORT_VERSION,
        "taskId": task_id,
        "baseModelId": model_id,
        "revision": revision,
        "tenantId": tenant_id,
        "tool": _TOOL,
        "toolVersion": _TOOL_VERSION,
        "durationMs": duration_ms,
        "cleanedFiles": cleaned_files,
        "generatedAt": datetime.now(timezone.utc).isoformat(),
        "summary": summary,
        "variants": entries,
    }


def overall_status(variant_statuses: list[str]) -> str:
    """由各变体状态推导扫描任务状态。

    任务「跑完」即 succeeded（即使个别变体 failed/warn）；失败体现在变体级状态与
    报告 summary，但不再整任务 failed（避免单变体误报阻断全局，便于其余变体落库/调度）。
    仅当没有任何变体产出结果时返回 failed（通常由上层基础设施错误触发 TASK_ERROR）。
    """
    if not variant_statuses:
        return "failed"
    return "succeeded"
