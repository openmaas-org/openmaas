# AI-MaaS - AI Model as a Service Platform
# Copyright (c) 2026 清如许 <solomonxu@163.com>
# SPDX-License-Identifier: Apache-2.0

"""TASK_ASSIGN / TASK_CANCEL 业务编排：变体识别 → 校验 → 元数据 → 报告。"""

from __future__ import annotations

import asyncio
import json
import logging
import re
import time
import urllib.request
from typing import Any

from maas_runtime.errors import RuntimeTaskError
from maas_runtime.protocol import ErrorCode, RunningTask, WsPayloads
from maas_runtime.storage import MinioStorage
from model_scanner import capabilities
from model_scanner import cleanup as cleanup_mod
from model_scanner import container
from model_scanner import sbom as sbom_mod
from model_scanner import malware
from model_scanner import metadata as md
from model_scanner import report as rp
from model_scanner import verify as vf_verify
from model_scanner.settings import ScannerSettings
from model_scanner.variants import (VariantFiles, _SHARED_NAMES, format_of, format_of_magic,
                                    identify_variants, needs_magic)

logger = logging.getLogger(__name__)

_BYTES_PER_PARAM = {"fp32": 4.0, "fp16": 2.0, "bf16": 2.0, "fp8": 1.0,
                    "int8": 1.0, "int4": 0.5, "q4": 0.5, "q5": 0.7, "q8": 1.0}


def _root_base(root_key: str) -> str:
    """统一根前缀；保证以 / 结尾。"""
    return root_key if root_key.endswith("/") else root_key + "/"


def _variant_dir(root_key: str, task_id: str, variant: str) -> str:
    """扫描变体产物目录：_scan/{taskId}/variants/{safeVariant}/。"""
    safe = "".join(ch if ch.isalnum() or ch in "._-" else "__" for ch in (variant or "default"))
    return f"{_root_base(root_key)}_scan/{task_id}/variants/{safe}/"


def _scan_sidecar(key: str, root_key: str) -> bool:
    """是否为扫描/平台侧车对象（不参与变体识别）。"""
    rel = key[len(_root_base(root_key)):] if key.startswith(_root_base(root_key)) else key
    if rel.startswith(("_scan/", "_scan_reports/")):
        return True
    base = rel.rsplit("/", 1)[-1]
    return base in {"_scan_report.json", "_report.json", "_sbom.cdx.json", "_provenance.json"}


class AssetScanHandler:
    """基模收尾扫描任务处理器：实现 SDK 的 RuntimeTaskHandler 契约。"""

    def __init__(self, connector: Any, settings: ScannerSettings, storage: MinioStorage) -> None:
        self._connector = connector
        self._settings = settings
        self._storage = storage
        self._running: dict[str, asyncio.Event] = {}
        self._sem = asyncio.Semaphore(max(1, settings.max_concurrency))

    async def on_assign(self, ctx: Any) -> None:
        """受理任务：校验规格、ACK、异步执行；重复 taskId 直接拒绝。"""
        spec = WsPayloads.AssetScanSpec.model_validate(ctx.spec)
        logger.info("[SCANNER TASK ASSIGN] taskId=%s modelId=%s revision=%s prefix=%s",
                    ctx.task_id, spec.baseModelId, spec.revision, spec.storagePrefix)
        if ctx.task_id in self._running:
            await self._connector.report_ack(ctx.task_id, False, "already running")
            return
        self._running[ctx.task_id] = asyncio.Event()
        await self._connector.report_ack(ctx.task_id, True)
        asyncio.create_task(self._execute(ctx, spec))

    async def on_cancel(self, task_id: str, reason: str) -> None:
        """触发取消事件，由扫描循环在变体边界响应。"""
        event = self._running.get(task_id)
        if event is not None:
            logger.info("[SCANNER TASK CANCEL] taskId=%s reason=%s", task_id, reason)
            event.set()

    def running_tasks(self) -> list[RunningTask]:
        """上报在途任务快照，供 NODE_REGISTER 重连对账。"""
        return [RunningTask(taskId=task_id, status="running", progress=0)
                for task_id in self._running]

    async def _execute(self, ctx: Any, spec: WsPayloads.AssetScanSpec) -> None:
        """执行并统一上报终态。"""
        try:
            async with self._sem:
                await asyncio.wait_for(self._run_pipeline(ctx, spec), ctx.timeout_seconds)
        except asyncio.CancelledError:
            await self._connector.report_result(ctx.task_id, "cancelled")
        except RuntimeTaskError as exc:
            logger.error("[SCANNER REPORT ERROR] taskId=%s code=%s message=%s",
                         ctx.task_id, exc.code, exc.message)
            await self._connector.report_error(ctx.task_id, exc.code, exc.message, exc.detail)
        except Exception as exc:  # noqa: BLE001 - 兜底为可重试错误
            logger.exception("[SCANNER REPORT ERROR] taskId=%s", ctx.task_id)
            await self._connector.report_error(
                ctx.task_id, ErrorCode.INTERNAL_ERROR, str(exc) or type(exc).__name__)
        finally:
            self._running.pop(ctx.task_id, None)

    async def _run_pipeline(self, ctx: Any, spec: WsPayloads.AssetScanSpec) -> None:
        """扫描全流程。"""
        started = time.monotonic()
        bucket, root_key = MinioStorage.parse_uri(spec.storagePrefix)
        keys = [k for k in self._storage.list_objects(bucket, root_key)
                if not _scan_sidecar(k, root_key)]  # 排除扫描/平台侧车
        if not keys:
            raise RuntimeTaskError(ErrorCode.MODEL_FORMAT_UNSUPPORTED,
                                   f"no objects under {spec.storagePrefix}")
        magic = self._magic_formats(bucket, root_key, keys)
        settings = self._settings
        variants = identify_variants(
            spec.storagePrefix, keys,
            magic_of=lambda r: magic.get(r),
            read_json=lambda r: md.read_small_json(self._storage, bucket, root_key + r, settings))
        manifest = self._read_manifest(bucket, root_key)
        removed = cleanup_mod.cleanup_temp(self._storage, bucket, root_key)
        shared_missing = self._missing_shared(bucket, root_key)
        if shared_missing:
            # 公共文件缺失仅告警，不作为失败条件（如纯 GGUF/ONNX 仓库无 config.json）
            logger.info("[SCANNER PUBLIC FILE MISSING] taskId=%s missing=%s (non-fatal)",
                        ctx.task_id, shared_missing)
        logger.info("[SCANNER VARIANTS IDENTIFIED] taskId=%s count=%s variants=%s cleaned=%s",
                    ctx.task_id, len(variants), [v.variant for v in variants], len(removed))

        cancel = self._running.get(ctx.task_id)
        sem = asyncio.Semaphore(max(1, self._settings.variant_concurrency))

        async def run_variant(index: int, variant: VariantFiles) -> tuple[dict, str]:
            async with sem:
                if cancel is not None and cancel.is_set():
                    raise asyncio.CancelledError()
                return await self._scan_variant(
                    ctx, bucket, root_key, spec, variant, manifest, index, len(variants),
                    magic)

        results = await asyncio.gather(*(run_variant(i, v) for i, v in enumerate(variants)),
                                       return_exceptions=True)
        entries: list[dict] = []
        statuses_all: list[str] = []
        for index, result in enumerate(results):
            if isinstance(result, BaseException):
                if isinstance(result, asyncio.CancelledError):
                    raise result
                variant = variants[index]
                logger.error("[SCANNER VARIANT ERROR] taskId=%s variant=%s: %r",
                             ctx.task_id, variant.variant, result)
                error = {"code": "scan_variant_error",
                         "message": str(result) or type(result).__name__,
                         "detail": type(result).__name__, "count": 1}
                entry = rp.build_failed_variant_report(
                    tenant_id=self._settings.tenant_id, model_id=spec.baseModelId,
                    revision=spec.revision, variant=variant.variant,
                    storage_prefix=f"s3://{bucket}/{variant.prefix}", error=error,
                    task_id=ctx.task_id, runtime=self._runtime_context())
                entry["variant"] = variant.variant
                entries.append(entry)
                statuses_all.append("failed")
            else:
                entries.append(result[0])
                statuses_all.append(result[1])

        # 组合变体（管线整体）：声明了管线组件时，汇总组件结果为单一可部署单位 default
        combined = self._combined_report(ctx, bucket, root_key, spec, variants, entries)
        if combined is not None:
            entries.insert(0, combined)
            statuses_all.insert(0, combined["status"])

        aggregate = rp.summarize(tenant_id=self._settings.tenant_id,
                                 model_id=spec.baseModelId, revision=spec.revision,
                                 entries=entries, cleaned_files=len(removed),
                                 task_id=ctx.task_id,
                                 duration_ms=int((time.monotonic() - started) * 1000))
        raw = _dumps(aggregate)
        # 统一写入 _scan/{taskId}/，不再写根目录别名
        agg_key = f"{_root_base(root_key)}_scan/{ctx.task_id}/_scan_report.json"
        agg_uri = self._storage.put_bytes(bucket, agg_key, raw)
        self._retain_scan_reports(bucket, root_key)
        overall = rp.overall_status(statuses_all)
        logger.info("[SCANNER TASK COMPLETE] taskId=%s variants=%s status=%s report=%s",
                    ctx.task_id, len(entries), overall, agg_uri)
        await self._connector.report_progress(ctx.task_id, "completed", 100)
        await self._connector.report_result(ctx.task_id, overall, output_uri=agg_uri)

    def _runtime_context(self) -> dict:
        """运行时上下文（nodeId/内存配额/阈值），随报告 meta.runtime 上报，供提示透明化。"""
        s = self._settings
        return {
            "nodeId": s.node_id,
            "memoryLimitBytes": container.memory_limit_bytes(),
            "malwareExternalMaxBytes": self._scan_budget_bytes(),
            "malwareMaxBytes": self._scan_budget_bytes(),
            "onnxMaxBytes": s.onnx_max_bytes,
            "reportHistoryKeep": s.report_history_keep,
        }

    def _combined_report(self, ctx: Any, bucket: str, root_key: str,
                         spec: WsPayloads.AssetScanSpec, variants: list,
                         entries: list[dict]) -> dict | None:
        """汇总管线组件为组合变体（default）；不重扫权重。无组件或已存在 default 时返回 None。"""
        comps = [v for v in variants if getattr(v, "role", "model") == "component"]
        if not comps:
            return None
        if any(getattr(v, "variant", None) == "default" for v in variants):
            return None  # 已存在根级 default，避免主键冲突
        comp_names = {v.variant for v in comps}
        comp_entries = [e for e in entries if e.get("variant") in comp_names]
        if not comp_entries:
            return None

        priority = {"failed": 0, "quarantined": 1, "blocked": 2, "warn": 3, "ready": 4}
        status = min((str(e.get("status") or "failed") for e in comp_entries),
                     key=lambda s: priority.get(s, 4))
        disposition = {"failed": "block", "quarantined": "quarantine",
                       "blocked": "block", "warn": "warn", "ready": "allow"}.get(status, "block")

        files_all: list[str] = []
        weights_all: set[str] = set()
        for v in comps:
            relp = v.prefix[len(root_key):] if v.prefix.startswith(root_key) else ""
            files_all.extend(relp + f for f in v.files)
            weights_all.update(relp + w for w in v.weights)
        if variants:
            files_all.extend(variants[0].shared)
        files_all = sorted(set(files_all))
        sizes: dict[str, int] = {}
        for rel in files_all:
            try:
                sizes[rel] = self._storage.object_size(bucket, root_key + rel)
            except Exception:  # noqa: BLE001
                sizes[rel] = 0

        combined = VariantFiles(variant="default", prefix=root_key, root_prefix=root_key,
                                files=files_all, weights=sorted(weights_all),
                                role="model", role_source="pipeline")
        report = rp.build_variant_report(
            tenant_id=self._settings.tenant_id, model_id=spec.baseModelId, revision=spec.revision,
            vf=combined, storage_prefix=f"s3://{bucket}/{root_key}", status=status,
            disposition=disposition, checks=[], statuses={}, hashes={}, sizes=sizes,
            architecture={}, quantization={},
            license_info=self._merge_license([e.get("license") for e in comp_entries]),
            compatibility={}, attempts=1, task_id=ctx.task_id, runtime=self._runtime_context(),
            duration_ms=0,
            security=self._merge_security([e.get("security") for e in comp_entries]))
        report_uri = self._storage.put_bytes(
            bucket, _variant_dir(root_key, ctx.task_id, "default") + "report.json", _dumps(report))
        logger.info("[SCANNER COMBINED] taskId=%s components=%s status=%s",
                    ctx.task_id, sorted(comp_names), status)
        entry = dict(report)
        entry["variant"] = "default"
        entry["reportUri"] = report_uri
        return entry

    def _merge_security(self, secs: list) -> dict:
        """合并组件安全结果为组合变体安全结果（取最差等级）。"""
        order = {"risk": 0, "warn": 1, "unknown": 2, "safe": 3, "skipped": 4}
        valid = [s for s in secs if isinstance(s, dict)]
        scanners: list = []
        file_details: list = []
        depth = False
        sandbox = "unavailable"
        for s in valid:
            scanners.extend(s.get("scanners") or [])
            file_details.extend(s.get("file_details") or [])
            depth = depth or bool(s.get("depthLimited"))
            if s.get("sandbox") == "ok":
                sandbox = "ok"
        level = min((str(s.get("level") or "skipped") for s in valid),
                    key=lambda x: order.get(x, 9)) if valid else "skipped"
        return {"level": level, "scanners": scanners, "file_details": file_details,
                "sandbox": sandbox, "depthLimited": depth,
                "depthNote": "组合变体：部分组件深度扫描受限" if depth else None}

    def _merge_license(self, lics: list) -> dict:
        """合并组件许可为组合变体许可（取最差）。"""
        order = {"block": 0, "warn": 1, "pass": 2}
        valid = [l for l in lics if isinstance(l, dict)]
        if not valid:
            return {"declared": None, "matchType": "unknown", "status": "warn",
                    "evidence": "管线许可未知", "source": "none"}
        worst = min(valid, key=lambda l: order.get(str(l.get("status") or "warn"), 9))
        return {"declared": worst.get("declared"),
                "matchType": worst.get("matchType") or "unknown",
                "status": worst.get("status") or "warn",
                "evidence": worst.get("evidence"), "source": worst.get("source")}

    def _object_head(self, bucket: str, key: str, n: int = 16) -> bytes | None:
        """读取对象头前 n 字节（失败返回 None）。"""
        try:
            return self._storage.get_bytes(bucket, key, 0, n)
        except Exception:  # noqa: BLE001
            return None

    def _magic_formats(self, bucket: str, root_key: str,
                       keys: list[str]) -> dict[str, str]:
        """对后缀不可靠的对象读取头字节并判定格式（rel → format）。"""
        out: dict[str, str] = {}
        for key in keys:
            rel = key[len(root_key):] if key.startswith(root_key) else key
            rel = rel.lstrip("/")
            base = rel.rsplit("/", 1)[-1]
            if not rel or base in _SHARED_NAMES or base.startswith(("_", ".")):
                continue
            if not needs_magic(rel):
                continue
            fmt = format_of_magic(self._object_head(bucket, key) or b"")
            if fmt:
                out[rel] = fmt
        return out

    def _scan_budget_bytes(self) -> int:
        """深度扫描阈值 = 容器内存 − 预留（默认 512MiB）；未知回退 256MiB。"""
        limit = container.memory_limit_bytes()
        reserve_mb = int(getattr(self._settings, "malware_memory_reserve_mb", 512) or 0)
        if limit <= 0:
            return 256 * 1024 * 1024
        budget = limit - reserve_mb * 1024 * 1024
        return budget if budget > 0 else max(1, limit // 4)

    def _retain_scan_reports(self, bucket: str, root_key: str) -> None:
        """保留最近 N 版扫描报告（按 taskId 目录），删除更旧目录对象。"""
        keep = max(1, int(getattr(self._settings, "report_history_keep", 10) or 10))
        prefix = f"{_root_base(root_key)}_scan/"
        try:
            keys = [k for k in self._storage.list_objects(bucket, prefix) if k.startswith(prefix)]
        except Exception:  # noqa: BLE001
            return
        task_ids = sorted({k[len(prefix):].split("/", 1)[0] for k in keys if len(k) > len(prefix)},
                          reverse=True)  # 雪花 ID 单调递增
        for tid in task_ids[keep:]:
            for k in [k for k in keys if k.startswith(f"{prefix}{tid}/")]:
                try:
                    self._storage.remove(bucket, k)
                except Exception:  # noqa: BLE001
                    pass

    async def _scan_variant(self, ctx: Any, bucket: str, root_key: str,
                            spec: WsPayloads.AssetScanSpec, variant: VariantFiles, manifest: dict,
                            index: int, total: int,
                            magic: dict[str, str] | None = None) -> tuple[dict, str]:
        """扫描单个变体：校验 + 元数据 + 合规 + 报告落盘（分批上报、中途可取消）。

        不依赖公共文件存在：config.json 等缺失仅使元数据降级为 warn（见规划）。
        """
        started = time.monotonic()
        base_pct = int(index / total * 100)
        span = max(1, int(100 / total))
        await self._progress(ctx, "verifying", base_pct, variant, index, total)
        # 同步重活放入线程执行，避免阻塞事件循环（否则取消/心跳/进度无法响应）
        checks, statuses = await asyncio.to_thread(
            vf_verify.verify_variant, self._storage, bucket, variant, self._settings)
        self._check_cancel(ctx)
        await self._progress(ctx, "metadata_extracting", base_pct + span // 3,
                             variant, index, total)
        architecture, quantization, meta = await asyncio.to_thread(
            md.extract_metadata, self._storage, bucket, variant, self._settings)
        self._check_cancel(ctx)
        await self._progress(ctx, "scanning", base_pct + span * 2 // 3, variant, index, total)
        if self._settings.malware_scan_enabled:
            security = await asyncio.to_thread(
                malware.scan_variant, self._storage, bucket, variant, self._settings, magic)
        else:
            security = malware.disabled_security()
        self._check_cancel(ctx)
        await self._progress(ctx, "compliance_checking", base_pct + span * 2 // 3,
                             variant, index, total)
        license_info = await asyncio.to_thread(
            md.extract_license, self._storage, bucket, variant, self._settings)
        self._check_cancel(ctx)
        compatibility = self._compatibility(variant, architecture, quantization)
        hashes = await asyncio.to_thread(self._hashes, manifest, root_key, variant)
        sizes = await asyncio.to_thread(self._sizes, bucket, root_key, variant)

        structural_ok = all(c.ok for c in checks) and \
            not any(s in ("missing", "mismatch") for s in statuses.values())
        has_warn_check = any(c.ok and c.severity == "warn" for c in checks)
        if not structural_ok:
            status = "failed"
            disposition = "block"
        elif security.get("level") == "risk":
            status = "quarantined"
            disposition = "quarantine"
        elif security.get("level") == "warn" or has_warn_check or security.get("depthLimited"):
            # 可疑（medium）/工具能力不可判定/深度扫描受限 → warn：不阻断但需人工 ack
            status = "warn"
            disposition = "warn"
        else:
            status = "ready"
            disposition = "allow" if license_info["status"] == "pass" else "warn"

        report = rp.build_variant_report(
            tenant_id=self._settings.tenant_id, model_id=spec.baseModelId, revision=spec.revision,
            vf=variant, storage_prefix=f"s3://{bucket}/{variant.prefix}",
            status=status, disposition=disposition, checks=checks, statuses=statuses,
            hashes=hashes, sizes=sizes, architecture=architecture, quantization=quantization,
            license_info=license_info, compatibility=compatibility, attempts=1, task_id=ctx.task_id,
            runtime=self._runtime_context(), formats=magic,
            duration_ms=int((time.monotonic() - started) * 1000), security=security)
        try:
            caps = capabilities.detect(self._settings)
            report.setdefault("meta", {}).setdefault("toolVersions", {}).update(caps.get("tools", {}))
        except Exception:  # noqa: BLE001
            pass
        report_key = _variant_dir(root_key, ctx.task_id, variant.variant) + "report.json"
        report_uri = self._storage.put_bytes(bucket, report_key, _dumps(report))
        logger.info("[SCANNER VARIANT DONE] taskId=%s variant=%s status=%s disposition=%s",
                    ctx.task_id, variant.variant, status, disposition)
        entry = dict(report)
        entry["variant"] = variant.variant
        entry["reportUri"] = report_uri
        provenance_kit = self._call_provenance(bucket, variant)
        entry["provenanceKit"] = provenance_kit
        try:
            caps = capabilities.detect(self._settings)
            sbom_uri, prov_uri = sbom_mod.write_artifacts(
                self._storage, bucket, variant, model_id=spec.baseModelId, revision=spec.revision,
                manifest=manifest, node_id=self._settings.node_id,
                tool_versions=caps.get("tools", {}), settings=self._settings,
                provenance_kit=provenance_kit,
                output_prefix=_variant_dir(root_key, ctx.task_id, variant.variant))
            entry["sbomUri"] = sbom_uri
            entry["provenanceUri"] = prov_uri
        except Exception as ex:  # noqa: BLE001 - SBOM/溯源失败不影响扫描结论
            logger.debug("[SCANNER SBOM] failed variant=%s: %s", variant.variant, ex)
        return entry, status

    def _missing_shared(self, bucket: str, root_key: str) -> list[str]:
        """检查必需公共文件是否存在（存在性优先，避免二次读盘）。"""
        required = ("config.json",)
        missing: list[str] = []
        for name in required:
            try:
                self._storage.object_size(bucket, root_key + name)
            except Exception:  # noqa: BLE001
                missing.append(name)
        return missing

    async def _progress(self, ctx: Any, phase: str, progress: int, variant: VariantFiles,
                        index: int, total: int) -> None:
        """上报阶段进度（带变体维度 metrics）。"""
        await self._connector.report_progress(
            ctx.task_id, phase, max(0, min(progress, 99)),
            metrics={"variant": variant.variant, "index": index + 1, "total": total})

    def _check_cancel(self, ctx: Any) -> None:
        """在阶段边界响应取消。"""
        event = self._running.get(ctx.task_id)
        if event is not None and event.is_set():
            raise asyncio.CancelledError()

    def _call_provenance(self, bucket: str, variant: VariantFiles) -> dict | None:
        """调用 provenance sidecar 做血缘识别；未启用/失败返回降级结果。"""
        if not self._settings.provenance_kit_enabled or not self._settings.provenance_url:
            return None
        payload = json.dumps({"storagePrefix": f"s3://{bucket}/{variant.prefix}",
                              "mode": self._settings.provenance_mode}).encode("utf-8")
        url = self._settings.provenance_url.rstrip("/") + "/scan"
        req = urllib.request.Request(url, data=payload,
                                     headers={"Content-Type": "application/json"})
        try:
            with urllib.request.urlopen(req, timeout=self._settings.provenance_timeout_s) as resp:
                data = json.loads(resp.read())
            if data.get("status") == "ok":
                result = data.get("result") or {}
                return {"status": "ok", "mode": data.get("mode"), **result}
            return {"status": data.get("status", "unavailable"), "error": data.get("error")}
        except Exception as ex:  # noqa: BLE001 - 降级，不阻断扫描
            logger.warning("[SCANNER PROVENANCE] unavailable: %s", ex)
            return {"status": "unavailable", "error": str(ex)}

    @staticmethod
    def _compatibility(variant: VariantFiles, architecture: dict, quantization: dict) -> dict:
        """由格式与参数量推断兼容性。"""
        engines: set[str] = set()
        for rel in variant.weights:
            fmt = format_of(rel)
            if fmt in ("safetensors", "bin", "pt"):
                engines.update(("transformers", "vllm"))
            elif fmt == "gguf":
                engines.update(("llama.cpp", "ollama"))
            elif fmt == "onnx":
                engines.add("onnxruntime")
        min_vram = None
        params = architecture.get("params")
        precision = (quantization.get("precision") or "").lower()
        bytes_per = _BYTES_PER_PARAM.get(precision)
        if params and bytes_per:
            min_vram = int(params * bytes_per * 1.2 / (1024 * 1024))
        # ONNX 图优化级别标注（文件名如 model_O2.onnx / *_O4.onnx）
        opt_levels = sorted({m.group(1) for rel in variant.weights
                             if (m := re.search(r"_O([1-4])\.onnx$", rel, re.IGNORECASE))})
        return {"engines": sorted(engines), "minVramMb": min_vram, "cudaVersion": None,
                "cpuOk": True, "macOk": "gguf" in [format_of(r) for r in variant.weights],
                "graphOptimizationLevels": opt_levels, "notes": None}

    @staticmethod
    def _hashes(manifest: dict, root_key: str, variant: VariantFiles) -> dict[str, str | None]:
        """从拉取清单复用哈希（按 objectKey 相对扫描根映射）。"""
        result: dict[str, str | None] = {}
        for item in (manifest.get("files") or []):
            object_key = str(item.get("objectKey", ""))
            if not object_key.startswith(root_key):
                continue
            rel = object_key[len(root_key):]
            result[rel] = item.get("sha256")
        return result

    def _sizes(self, bucket: str, root_key: str, variant: VariantFiles) -> dict[str, int]:
        """读取文件对象大小（用于报告 files.size）。"""
        sizes: dict[str, int] = {}
        for rel in set(variant.files) | set(variant.shared):
            key = variant.prefix + rel if rel in variant.files else root_key + rel
            try:
                sizes[rel] = self._storage.object_size(bucket, key)
            except Exception:  # noqa: BLE001
                sizes[rel] = 0
        return sizes

    def _read_manifest(self, bucket: str, root_key: str) -> dict:
        """读取拉取期清单（不存在返回空）。"""
        try:
            return self._storage.get_json(bucket, root_key + "_manifest.json") or {}
        except Exception:  # noqa: BLE001
            return {}


def _dumps(doc: dict) -> bytes:
    """稳定序列化（便于哈希与 diff）。"""
    import json

    return json.dumps(doc, ensure_ascii=False, sort_keys=True,
                      separators=(",", ":")).encode("utf-8")
