# AI-MaaS - AI Model as a Service Platform
# Copyright (c) 2026 清如许 <solomonxu@163.com>
# SPDX-License-Identifier: Apache-2.0

"""报告组装（对齐 docs/protocol/runtime/dataset-asset.schema.json）。"""

from __future__ import annotations

from datetime import datetime, timezone

_TOOL = "dataset-scanner"
_TOOL_VERSION = "0.1.0"
_REPORT_VERSION = "1.0"


def build_group(*, key: str, name: str, kind: str, status: str,
                files: list[dict], schema: dict | None = None,
                stats: dict | None = None, validation: dict | None = None,
                media: dict | None = None, error: dict | None = None) -> dict:
    """单个 split/文件组结果。"""
    return {
        "groupKey": key,
        "name": name,
        "kind": kind,
        "status": status,
        "files": files,
        "schema": schema,
        "stats": stats or {"rows": None, "bytes": None, "langs": None,
                           "uniqueRows": None, "duplicates": None},
        "validation": validation,
        "media": media,
        "error": error,
    }


def build_report(*, tenant_id: int, dataset_id: int, version: int, storage_prefix: str,
                 status: str, disposition: str, groups: list[dict], checks: list[dict],
                 structure: dict | None, stats: dict, license_info: dict, compliance: str,
                 errors: list[dict], warnings: list[dict], duration_ms: int,
                 dedup: dict | None = None, tool_versions: dict | None = None) -> dict:
    """聚合报告。"""
    return {
        "reportVersion": _REPORT_VERSION,
        "datasetKey": {"tenantId": tenant_id, "datasetId": dataset_id, "version": str(version)},
        "storagePrefix": storage_prefix,
        "status": status,
        "disposition": disposition,
        "groups": groups,
        "checks": checks,
        "structure": structure,
        "dedup": dedup,
        "stats": stats,
        "license": license_info,
        "compliance": compliance,
        "error": errors[0] if errors else None,
        "errors": errors,
        "warnings": warnings,
        "meta": {
            "toolVersions": {"dataset-scanner": _TOOL_VERSION, **(tool_versions or {})},
            "durationMs": duration_ms,
            "finishedAt": datetime.now(timezone.utc).isoformat(),
        },
    }


def summarize(groups: list[dict], total_bytes: int) -> dict:
    """全局统计概要。"""
    total_rows = 0
    has_rows = False
    for g in groups:
        rows = (g.get("stats") or {}).get("rows")
        if isinstance(rows, int):
            total_rows += rows
            has_rows = True
    return {
        "totalRows": total_rows if has_rows else None,
        "totalBytes": total_bytes,
        "groups": len(groups),
        "langs": None,
    }
