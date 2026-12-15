# AI-MaaS - AI Model as a Service Platform
# Copyright (c) 2026 清如许 <solomonxu@163.com>
# SPDX-License-Identifier: Apache-2.0

"""TASK_ASSIGN / TASK_CANCEL 业务编排：数据集倒排索引构建。"""

from __future__ import annotations

import asyncio
import json
import logging
import time
from typing import Any

from maas_runtime.errors import RuntimeTaskError
from maas_runtime.protocol import ErrorCode, RunningTask, WsPayloads
from maas_runtime.storage import MinioStorage
from dataset_indexer import index as bm25
from dataset_indexer.settings import IndexerSettings

logger = logging.getLogger(__name__)

_TEXT_FORMATS = {"jsonl", "json", "csv", "tsv", "txt"}
_SYSTEM_PREFIX = ("_", ".")


def _format_of(rel: str) -> str:
    name = rel.rsplit("/", 1)[-1]
    ext = name.rsplit(".", 1)[-1].lower() if "." in name else ""
    if ext in ("jsonl", "json"):
        return "jsonl"
    return ext or "other"


def _is_system(rel: str) -> bool:
    first = rel.split("/", 1)[0]
    return first.startswith(_SYSTEM_PREFIX)


def _dumps(doc: dict) -> bytes:
    return json.dumps(doc, ensure_ascii=False, separators=(",", ":")).encode("utf-8")


class DatasetIndexHandler:
    """数据集检索索引处理器：实现 SDK 的 RuntimeTaskHandler 契约。"""

    def __init__(self, connector: Any, settings: IndexerSettings, storage: MinioStorage) -> None:
        self._connector = connector
        self._settings = settings
        self._storage = storage
        self._running: dict[str, asyncio.Event] = {}
        self._sem = asyncio.Semaphore(max(1, settings.max_concurrency))

    async def on_assign(self, ctx: Any) -> None:
        spec = WsPayloads.DatasetIndexSpec.model_validate(ctx.spec)
        logger.info("[INDEXER ASSIGN] taskId=%s datasetId=%s out=%s",
                    ctx.task_id, spec.datasetId, spec.outputPrefix)
        if ctx.task_id in self._running:
            await self._connector.report_ack(ctx.task_id, False, "already running")
            return
        self._running[ctx.task_id] = asyncio.Event()
        await self._connector.report_ack(ctx.task_id, True)
        asyncio.create_task(self._execute(ctx, spec))

    async def on_cancel(self, task_id: str, reason: str) -> None:
        event = self._running.get(task_id)
        if event is not None:
            logger.info("[INDEXER CANCEL] taskId=%s reason=%s", task_id, reason)
            event.set()

    def running_tasks(self) -> list[RunningTask]:
        return [RunningTask(taskId=tid, status="running", progress=0) for tid in self._running]

    async def _execute(self, ctx: Any, spec: WsPayloads.DatasetIndexSpec) -> None:
        try:
            async with self._sem:
                await asyncio.wait_for(self._run_pipeline(ctx, spec), ctx.timeout_seconds)
        except asyncio.CancelledError:
            await self._connector.report_result(ctx.task_id, "cancelled")
        except RuntimeTaskError as exc:
            await self._connector.report_error(ctx.task_id, exc.code, exc.message, exc.detail)
        except Exception as exc:  # noqa: BLE001
            logger.exception("[INDEXER ERROR] taskId=%s", ctx.task_id)
            await self._connector.report_error(
                ctx.task_id, ErrorCode.INTERNAL_ERROR, str(exc) or type(exc).__name__)
        finally:
            self._running.pop(ctx.task_id, None)

    async def _run_pipeline(self, ctx: Any, spec: WsPayloads.DatasetIndexSpec) -> None:
        started = time.monotonic()
        src_bucket, src_prefix = MinioStorage.parse_uri(spec.storagePrefix)
        out_bucket, out_prefix = MinioStorage.parse_uri(spec.outputPrefix)
        text_fields = (spec.options or {}).get("textFields")
        await self._connector.report_progress(ctx.task_id, "indexing", 5)

        keys = [k for k in self._storage.list_objects(src_bucket, src_prefix)
                if not _is_system(k[len(src_prefix):])]
        texts: list[str] = []
        files = 0
        truncated = False
        for key in keys:
            if self._running.get(ctx.task_id) is not None and self._running[ctx.task_id].is_set():
                raise asyncio.CancelledError()
            rel = key[len(src_prefix):]
            fmt = _format_of(rel)
            if fmt not in _TEXT_FORMATS:
                continue
            size = self._storage.object_size(src_bucket, key)
            if size > self._settings.max_file_bytes:
                continue
            raw = self._storage.get_bytes(src_bucket, key, 0, size).decode("utf-8", errors="ignore")
            lines = [ln for ln in raw.splitlines() if ln.strip()]
            texts.extend(bm25.docs_from_lines(fmt, lines, text_fields))
            files += 1
            if len(texts) >= self._settings.max_docs:
                truncated = True
                texts = texts[: self._settings.max_docs]
                break

        if not texts:
            raise RuntimeTaskError(ErrorCode.MODEL_FORMAT_UNSUPPORTED,
                                   f"no indexable text under {spec.storagePrefix}")
        await self._connector.report_progress(ctx.task_id, "indexing", 60)
        index = bm25.build_index(texts, max_doc_chars=self._settings.max_doc_chars)
        index_dir = out_prefix + str(ctx.task_id) + "/"
        self._storage.put_bytes(out_bucket, index_dir + "index.json", _dumps(index))
        report = {
            "tool": "dataset-indexer", "toolVersion": "0.1.0",
            "kind": "bm25", "docCount": index["docCount"], "termCount": len(index["df"]),
            "files": files, "truncated": truncated,
            "durationMs": int((time.monotonic() - started) * 1000),
        }
        self._storage.put_bytes(out_bucket, index_dir + "report.json", _dumps(report))
        logger.info("[INDEXER COMPLETE] taskId=%s docs=%s terms=%s files=%s",
                    ctx.task_id, index["docCount"], len(index["df"]), files)
        await self._connector.report_progress(ctx.task_id, "completed", 100)
        await self._connector.report_result(
            ctx.task_id, "succeeded", output_uri=f"s3://{out_bucket}/{index_dir}",
                                            metrics={"docCount": index["docCount"],
                                                     "termCount": len(index["df"])})
