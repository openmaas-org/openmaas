# AI-MaaS - AI Model as a Service Platform
# Copyright (c) 2026 清如许 <solomonxu@163.com>
# SPDX-License-Identifier: Apache-2.0

"""TASK_ASSIGN / TASK_CANCEL 业务编排：数据集收尾分析（split/文件组粒度）。"""

from __future__ import annotations

import asyncio
import hashlib
import io
import json
import logging
import time
from typing import Any

from maas_runtime.errors import RuntimeTaskError
from maas_runtime.protocol import ErrorCode, RunningTask, WsPayloads
from maas_runtime.storage import MinioStorage
from dataset_scanner import groups as gp
from dataset_scanner import metadata as md
from dataset_scanner import report as rp
from dataset_scanner.settings import DatasetScannerSettings

logger = logging.getLogger(__name__)


class DatasetScanHandler:
    """数据集收尾扫描处理器：实现 SDK 的 RuntimeTaskHandler 契约。"""

    def __init__(self, connector: Any, settings: DatasetScannerSettings,
                 storage: MinioStorage) -> None:
        self._connector = connector
        self._settings = settings
        self._storage = storage
        self._running: dict[str, asyncio.Event] = {}
        self._sem = asyncio.Semaphore(max(1, settings.max_concurrency))

    async def on_assign(self, ctx: Any) -> None:
        """受理任务：校验、ACK、异步执行；重复 taskId 拒绝。"""
        spec = WsPayloads.DatasetScanSpec.model_validate(ctx.spec)
        logger.info("[DATASET SCANNER ASSIGN] taskId=%s datasetId=%s version=%s prefix=%s",
                    ctx.task_id, spec.datasetId, spec.version, spec.storagePrefix)
        if ctx.task_id in self._running:
            await self._connector.report_ack(ctx.task_id, False, "already running")
            return
        self._running[ctx.task_id] = asyncio.Event()
        await self._connector.report_ack(ctx.task_id, True)
        asyncio.create_task(self._execute(ctx, spec))

    async def on_cancel(self, task_id: str, reason: str) -> None:
        """触发取消事件。"""
        event = self._running.get(task_id)
        if event is not None:
            logger.info("[DATASET SCANNER CANCEL] taskId=%s reason=%s", task_id, reason)
            event.set()

    def running_tasks(self) -> list[RunningTask]:
        """在途任务快照。"""
        return [RunningTask(taskId=tid, status="running", progress=0) for tid in self._running]

    async def _execute(self, ctx: Any, spec: WsPayloads.DatasetScanSpec) -> None:
        """执行并统一上报终态。"""
        try:
            async with self._sem:
                await asyncio.wait_for(self._run_pipeline(ctx, spec), ctx.timeout_seconds)
        except asyncio.CancelledError:
            await self._connector.report_result(ctx.task_id, "cancelled")
        except RuntimeTaskError as exc:
            logger.error("[DATASET SCANNER ERROR] taskId=%s code=%s msg=%s",
                         ctx.task_id, exc.code, exc.message)
            await self._connector.report_error(ctx.task_id, exc.code, exc.message, exc.detail)
        except Exception as exc:  # noqa: BLE001
            logger.exception("[DATASET SCANNER ERROR] taskId=%s", ctx.task_id)
            await self._connector.report_error(
                ctx.task_id, ErrorCode.INTERNAL_ERROR, str(exc) or type(exc).__name__)
        finally:
            self._running.pop(ctx.task_id, None)

    async def _run_pipeline(self, ctx: Any, spec: WsPayloads.DatasetScanSpec) -> None:
        """扫描全流程。"""
        started = time.monotonic()
        bucket, root_key = MinioStorage.parse_uri(spec.storagePrefix)
        await self._progress(ctx, "verifying", 5)
        keys = self._storage.list_objects(bucket, root_key)
        if not keys:
            raise RuntimeTaskError(ErrorCode.MODEL_FORMAT_UNSUPPORTED,
                                   f"no objects under {spec.storagePrefix}")
        manifest = self._read_manifest(bucket, root_key)
        manifest_by_path = {m.get("path"): m for m in manifest if isinstance(m, dict)}
        groups = gp.identify_groups(root_key, keys)
        logger.info("[DATASET SCANNER GROUPS] taskId=%s count=%s keys=%s",
                    ctx.task_id, len(groups), [g.name for g in groups])

        checks: list[dict] = []
        checks.append({
            "kind": "manifest", "ok": bool(manifest),
            "tool": "dataset-scanner", "toolVersion": None,
            "detail": f"_manifest.json entries={len(manifest)}",
            "severity": "info" if manifest else "warn",
            "reasonCode": None if manifest else "manifest_missing",
        })

        group_reports: list[dict] = []
        errors: list[dict] = []
        warnings: list[dict] = []
        total = max(1, len(groups))
        for idx, g in enumerate(groups):
            if self._check_cancel(ctx):
                raise asyncio.CancelledError()
            group_reports.append(
                self._scan_group(ctx, bucket, root_key, g, manifest_by_path, idx, total))
        agg_errors = [gr for gr in group_reports if gr.get("status") == "failed"]
        if agg_errors:
            errors.append({"code": "dataset_group_failed", "message": f"{len(agg_errors)} groups failed",
                           "count": len(agg_errors)})

        await self._progress(ctx, "compliance_checking", 90)
        license_info = md.extract_license(self._storage, bucket, root_key, self._settings)
        total_bytes = sum(
            (f.get("size") or 0) for gr in group_reports for f in gr.get("files", []))
        stats = rp.summarize(group_reports, total_bytes)
        structure = {"splits": [
            {"name": gr["name"], "samples": (gr.get("stats") or {}).get("rows")}
            for gr in group_reports if gr.get("kind") == "split"]}
        examined = sum((gr.get("stats") or {}).get("rows") or 0 for gr in group_reports)
        unique = sum((gr.get("stats") or {}).get("uniqueRows") or 0 for gr in group_reports)
        dups = sum((gr.get("stats") or {}).get("duplicates") or 0 for gr in group_reports)
        dedup = {"examined": examined, "unique": unique, "duplicates": dups}

        failed = bool(errors)
        if failed:
            status, disposition, compliance = "failed", "block", "block"
        elif license_info["status"] == "warn":
            status, disposition, compliance = "warn", "warn", "warn"
        else:
            status, disposition, compliance = "ready", "allow", "pass"

        report = rp.build_report(
            tenant_id=self._settings.tenant_id, dataset_id=spec.datasetId, version=spec.version,
            storage_prefix=spec.storagePrefix, status=status, disposition=disposition,
            groups=group_reports, checks=checks, structure=structure, stats=stats,
            license_info=license_info, compliance=compliance, errors=errors, warnings=warnings,
            duration_ms=int((time.monotonic() - started) * 1000), dedup=dedup,
            tool_versions=self._tool_versions())
        report_base = root_key if root_key.endswith("/") else root_key.rsplit("/", 1)[0] + "/"
        report_key = report_base + "_scan/" + str(ctx.task_id) + "/_scan_report.json"
        uri = self._storage.put_bytes(bucket, report_key, _dumps(report))
        logger.info("[DATASET SCANNER COMPLETE] taskId=%s groups=%s status=%s report=%s",
                    ctx.task_id, len(group_reports), status, uri)
        await self._connector.report_progress(ctx.task_id, "completed", 100)
        await self._connector.report_result(ctx.task_id, "succeeded", output_uri=uri,
                                            metrics={"groups": len(group_reports),
                                                     "rows": stats.get("totalRows")})

    def _scan_group(self, ctx: Any, bucket: str, root_key: str, g: gp.Group,
                    manifest_by_path: dict, index: int, total: int) -> dict:
        """扫描单个 split/文件组：文件校验 + schema/统计。"""
        files: list[dict] = []
        group_status = "ok"
        group_bytes = 0
        analysis: dict | None = None
        for rel in g.files:
            obj_key = root_key + rel
            try:
                size = self._storage.object_size(bucket, obj_key)
            except Exception:  # noqa: BLE001
                files.append({"path": rel, "size": 0, "sha256": None,
                              "format": gp.format_of(rel), "status": "missing"})
                group_status = "failed"
                continue
            meta = manifest_by_path.get(rel) or {}
            declared = meta.get("size")
            status = "ok"
            if isinstance(declared, int) and declared != size:
                status = "mismatch"
                group_status = "failed"
            files.append({"path": rel, "size": size, "sha256": meta.get("sha256"),
                          "format": gp.format_of(rel), "status": status})
            group_bytes += size
            if analysis is None:
                analysis = self._analyze_structured(bucket, obj_key, rel, size)
        media_count = sum(1 for rel in g.files if gp.format_of(rel) in gp.MEDIA)
        if analysis is not None:
            rows = analysis.get("rows")
            unique_rows = analysis.get("uniqueRows")
            duplicates = analysis.get("duplicates")
        elif media_count > 0:
            # 媒体样本数 = 文件数（精确去重/字段校验不适用）
            rows = media_count
            unique_rows = media_count
            duplicates = 0
        else:
            rows = unique_rows = duplicates = None
        stats = {
            "rows": rows,
            "bytes": group_bytes,
            "langs": None,
            "uniqueRows": unique_rows,
            "duplicates": duplicates,
        }
        validation = analysis.get("validation") if analysis else None
        media_by: dict[str, int] = {}
        for rel in g.files:
            fmt = gp.format_of(rel)
            if fmt in gp.MEDIA:
                media_by[fmt] = media_by.get(fmt, 0) + 1
        media = {"byFormat": media_by} if media_by else None
        return rp.build_group(
            key=g.key, name=g.name, kind=g.kind, status=group_status, files=files,
            schema=analysis.get("schema") if analysis else None, stats=stats,
            validation=validation, media=media,
            error=None if group_status == "ok" else
            {"code": "group_check_failed", "message": f"{g.name} 存在缺失/大小不一致"})

    def _analyze_structured(self, bucket: str, obj_key: str, rel: str,
                            size: int) -> dict | None:
        """结构化文本分析：schema、行数、唯一性/精确去重、字段完整性（超阈值降级 None）。"""
        fmt = gp.format_of(rel)
        if size > self._settings.sample_max_bytes:
            return None
        if fmt == "parquet":
            try:
                raw = self._storage.get_bytes(bucket, obj_key, 0, size)
            except Exception:  # noqa: BLE001
                return None
            return self._analyze_parquet(raw)
        if fmt not in gp.STRUCTURED:
            return None
        try:
            raw = self._storage.get_bytes(bucket, obj_key, 0, size)
        except Exception:  # noqa: BLE001
            return None
        text = raw.decode("utf-8", errors="ignore")
        lines = [ln for ln in text.splitlines() if ln.strip()]
        if fmt in ("jsonl", "json"):
            required: list[str] = []
            missing = 0
            empty = 0
            seen: set[str] = set()
            duplicates = 0
            ok = 0
            for ln in lines:
                if not ln.lstrip().startswith("{"):
                    continue
                try:
                    obj = json.loads(ln)
                except Exception:  # noqa: BLE001
                    missing += 1
                    continue
                if not isinstance(obj, dict):
                    continue
                if not required:
                    required = list(obj.keys())
                if any(k not in obj for k in required):
                    missing += 1
                if any(obj.get(k) is None or obj.get(k) == "" for k in required):
                    empty += 1
                digest = hashlib.sha256(_canon(obj).encode("utf-8")).hexdigest()
                if digest in seen:
                    duplicates += 1
                else:
                    seen.add(digest)
                ok += 1
            schema = {"columns": [{"name": k, "type": "unknown"} for k in required]}
            return {"schema": schema, "rows": ok, "uniqueRows": len(seen), "duplicates": duplicates,
                    "validation": {"requiredFields": required, "missing": missing, "empty": empty}}
        if fmt in ("csv", "tsv"):
            sep = "," if fmt == "csv" else "\t"
            header = [c.strip() for c in (lines[0].split(sep) if lines else [])]
            seen = set()
            duplicates = 0
            empty = 0
            rows = 0
            for ln in lines[1:]:
                rows += 1
                if any(v.strip() == "" for v in ln.split(sep)):
                    empty += 1
                digest = hashlib.sha256(ln.encode("utf-8")).hexdigest()
                if digest in seen:
                    duplicates += 1
                else:
                    seen.add(digest)
            schema = {"columns": [{"name": c, "type": "string"} for c in header]}
            return {"schema": schema, "rows": rows, "uniqueRows": len(seen), "duplicates": duplicates,
                    "validation": {"requiredFields": header, "missing": 0, "empty": empty}}
        return None

    def _analyze_parquet(self, raw: bytes) -> dict | None:
        """Parquet 分析（pyarrow 可选）：行数与 schema；未安装则降级返回 None。"""
        try:
            import pyarrow.parquet as pq  # type: ignore
        except Exception:  # noqa: BLE001
            return None
        try:
            buf = io.BytesIO(raw)
            meta = pq.read_metadata(buf)
            buf.seek(0)
            schema = pq.read_schema(buf)
            cols = [{"name": f.name, "type": str(f.type)} for f in schema]
            return {"schema": {"columns": cols}, "rows": meta.num_rows,
                    "uniqueRows": None, "duplicates": None,
                    "validation": {"requiredFields": [c["name"] for c in cols],
                                   "missing": None, "empty": None}}
        except Exception:  # noqa: BLE001
            return None

    def _read_manifest(self, bucket: str, root_key: str) -> list:
        """读取拉取期清单（不存在返回空）。"""
        try:
            data = self._storage.get_json(bucket, root_key + "_manifest.json")
            return data if isinstance(data, list) else []
        except Exception:  # noqa: BLE001
            return []

    def _tool_versions(self) -> dict:
        """可选工具版本（pyarrow 等）。"""
        tools: dict[str, str] = {}
        try:
            import pyarrow  # type: ignore
            tools["pyarrow"] = getattr(pyarrow, "__version__", "unknown")
        except Exception:  # noqa: BLE001
            pass
        return tools

    async def _progress(self, ctx: Any, phase: str, progress: int) -> None:
        """上报阶段进度。"""
        await self._connector.report_progress(ctx.task_id, phase, max(0, min(progress, 99)))

    def _check_cancel(self, ctx: Any) -> bool:
        """阶段边界响应取消。"""
        event = self._running.get(ctx.task_id)
        return event is not None and event.is_set()


def _canon(obj: dict) -> str:
    """规范化 JSON（用于精确去重哈希）。"""
    return json.dumps(obj, ensure_ascii=False, sort_keys=True)


def _dumps(doc: dict) -> bytes:
    """稳定序列化。"""
    return json.dumps(doc, ensure_ascii=False, sort_keys=True,
                      separators=(",", ":")).encode("utf-8")
