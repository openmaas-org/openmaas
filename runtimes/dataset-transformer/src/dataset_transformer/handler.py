# AI-MaaS - AI Model as a Service Platform
# Copyright (c) 2026 清如许 <solomonxu@163.com>
# SPDX-License-Identifier: Apache-2.0

"""TASK_ASSIGN / TASK_CANCEL 业务编排：数据集派生处理（产出派生新版本）。"""

from __future__ import annotations

import asyncio
import hashlib
import json
import os
import logging
import time
from pathlib import Path
from typing import Any

from maas_runtime.errors import RuntimeTaskError
from maas_runtime.protocol import ErrorCode, RunningTask, WsPayloads
from maas_runtime.storage import MinioStorage, sha256_of_file
from dataset_transformer import ops
from dataset_transformer.settings import TransformerSettings

logger = logging.getLogger(__name__)

_UNUSED = "__unused"


def _dumps(doc: dict) -> bytes:
    return json.dumps(doc, ensure_ascii=False, sort_keys=True,
                      separators=(",", ":")).encode("utf-8")


class DatasetTransformHandler:
    """数据集派生处理处理器：实现 SDK 的 RuntimeTaskHandler 契约。"""

    def __init__(self, connector: Any, settings: TransformerSettings,
                 storage: MinioStorage) -> None:
        self._connector = connector
        self._settings = settings
        self._storage = storage
        self._running: dict[str, asyncio.Event] = {}
        self._sem = asyncio.Semaphore(max(1, settings.max_concurrency))

    async def on_assign(self, ctx: Any) -> None:
        spec = WsPayloads.DatasetTransformSpec.model_validate(ctx.spec)
        logger.info("[TRANSFORMER ASSIGN] taskId=%s datasetId=%s ops=%s out=%s",
                    ctx.task_id, spec.datasetId, [o.get("type") for o in spec.operations],
                    spec.outputPrefix)
        if ctx.task_id in self._running:
            await self._connector.report_ack(ctx.task_id, False, "already running")
            return
        self._running[ctx.task_id] = asyncio.Event()
        await self._connector.report_ack(ctx.task_id, True)
        asyncio.create_task(self._execute(ctx, spec))

    async def on_cancel(self, task_id: str, reason: str) -> None:
        event = self._running.get(task_id)
        if event is not None:
            logger.info("[TRANSFORMER CANCEL] taskId=%s reason=%s", task_id, reason)
            event.set()

    def running_tasks(self) -> list[RunningTask]:
        return [RunningTask(taskId=tid, status="running", progress=0) for tid in self._running]

    async def _execute(self, ctx: Any, spec: WsPayloads.DatasetTransformSpec) -> None:
        try:
            async with self._sem:
                await asyncio.wait_for(self._run_pipeline(ctx, spec), ctx.timeout_seconds)
        except asyncio.CancelledError:
            await self._connector.report_result(ctx.task_id, "cancelled")
        except RuntimeTaskError as exc:
            await self._connector.report_error(ctx.task_id, exc.code, exc.message, exc.detail)
        except Exception as exc:  # noqa: BLE001
            logger.exception("[TRANSFORMER ERROR] taskId=%s", ctx.task_id)
            await self._connector.report_error(
                ctx.task_id, ErrorCode.INTERNAL_ERROR, str(exc) or type(exc).__name__)
        finally:
            self._running.pop(ctx.task_id, None)

    async def _run_pipeline(self, ctx: Any, spec: WsPayloads.DatasetTransformSpec) -> None:
        started = time.monotonic()
        src_bucket, src_prefix = MinioStorage.parse_uri(spec.storagePrefix)
        out_bucket, out_prefix = MinioStorage.parse_uri(spec.outputPrefix)
        await self._connector.report_progress(ctx.task_id, "transforming", 5)
        # 输出前缀应为新版本；清理上次失败/重试遗留对象，避免 manifest 未声明的陈旧文件被训练读取。
        if out_bucket != src_bucket or out_prefix != src_prefix:
            for stale in list(self._storage.list_objects(out_bucket, out_prefix)):
                self._storage.remove(out_bucket, stale)

        op_names = [str(o.get("type")) for o in spec.operations]
        convert_op = next((o for o in spec.operations if o.get("type") == "convert"), {})
        sample_op = next((o for o in spec.operations if o.get("type") == "sample"), None)
        split_op = next((o for o in spec.operations if o.get("type") == "split"), None)
        tgt_fmt = convert_op.get("target")
        ratios = (split_op or {}).get("ratios", {"train": 0.9, "val": 0.05, "test": 0.05})
        order = [k for k, _ in sorted(ratios.items(), key=lambda kv: -kv[1])]
        stats = ops.TransformStats(ops=op_names)

        keys = [k for k in self._storage.list_objects(src_bucket, src_prefix)
                if not ops.is_system_file(k[len(src_prefix):])]
        if not keys:
            raise RuntimeTaskError(ErrorCode.MODEL_FORMAT_UNSUPPORTED,
                                   f"no objects under {spec.storagePrefix}")
        copy_op = next((o for o in spec.operations
                        if o.get("type") in ("copy-splits", "copy-files")), None)
        rels = [k[len(src_prefix):] for k in keys]
        media_keys = {rel: src_prefix + rel for rel in rels
                      if ops.format_of(rel) not in ops.TEXT_FORMATS
                      and ops.format_of(rel) != "parquet"
                      and not ops.is_archive(rel)}
        media_rels = set(media_keys)
        media_by_name: dict[str, list[str]] = {}
        for rel in media_rels:
            media_by_name.setdefault(rel.rsplit("/", 1)[-1].lower(), []).append(rel)
        mixed = bool(media_rels) and any(
            ops.format_of(rel) in ops.TEXT_FORMATS | {"parquet"} for rel in rels)
        text_fmts = {ops.format_of(rel) for rel in rels
                     if ops.format_of(rel) in ops.TEXT_FORMATS
                     or ops.format_of(rel) == "parquet"}
        if "split" in op_names and mixed and text_fmts - {"jsonl"}:
            raise RuntimeTaskError(
                ErrorCode.MODEL_FORMAT_UNSUPPORTED,
                "混合媒体 split 目前仅支持纯 JSONL 清单；请使用 JSONL 或纯媒体数据集")
        staging = self._settings.staging_dir / str(ctx.task_id)
        staging.mkdir(parents=True, exist_ok=True)
        self._stream_dir = staging / "_stream"
        self._stream_dir.mkdir(parents=True, exist_ok=True)

        outputs: dict[str, list[str]] = {}
        passthrough: dict[str, dict] = {}
        copied_outputs: dict[str, dict] = {}
        stream_outputs: dict[str, Path] = {}
        leakage_map: dict[str, str] = {}
        if copy_op is not None:
            if copy_op.get("type") == "copy-files":
                self._copy_files(keys, src_prefix, src_bucket, copy_op, copied_outputs,
                                 stats, leakage_map)
            else:
                self._copy_directories(keys, src_prefix, src_bucket, copy_op, copied_outputs,
                                       stats, leakage_map)
        total = max(1, len(keys))
        split_cursor = 0
        for i, key in enumerate(keys if copy_op is None else []):
            if self._running.get(ctx.task_id) is not None and self._running[ctx.task_id].is_set():
                raise asyncio.CancelledError()
            rel = key[len(src_prefix):]
            await self._connector.report_progress(ctx.task_id, "transforming",
                                                  min(90, 5 + int(i / total * 85)))
            if mixed and rel in media_rels:
                continue
            if ops.is_archive(rel) and "decompress" in op_names:
                self._expand_archive(src_bucket, key, rel, staging, outputs, stats)
                continue
            split_cursor += self._process_file(src_bucket, key, rel, spec, op_names, tgt_fmt,
                                               ratios, order, outputs, passthrough, copied_outputs,
                                               stats, stream_outputs, split_cursor,
                                               mixed, media_rels, media_keys, media_by_name, leakage_map)

        for rel, lines in outputs.items():
            body = ("\n".join(lines) + "\n").encode("utf-8") if lines else b""
            self._storage.put_bytes(out_bucket, out_prefix + rel, body)
            stats.output_files += 1
        for rel, copied in copied_outputs.items():
            self._storage.upload(out_bucket, out_prefix + rel, copied["local"])
            stats.output_files += 1
        for rel, path in stream_outputs.items():
            self._storage.upload(out_bucket, out_prefix + rel, path)
            stats.output_files += 1

        self._write_artifacts(out_bucket, out_prefix, outputs, passthrough, copied_outputs,
                              stream_outputs, stats, spec, str(ctx.task_id))
        await self._connector.report_progress(ctx.task_id, "completed", 100)
        await self._connector.report_result(
            ctx.task_id, "succeeded", output_uri=spec.outputPrefix,
            metrics={"outputFiles": stats.output_files, "outputRows": stats.output_rows,
                     "dedupRemoved": stats.dedup_removed, "piiMasked": stats.pii_masked})
        logger.info("[TRANSFORMER COMPLETE] taskId=%s files=%s rows=%s dedup=%s pii=%s",
                    ctx.task_id, stats.output_files, stats.output_rows,
                    stats.dedup_removed, stats.pii_masked)

    def _copy_files(self, keys: list[str], src_prefix: str, bucket: str,
                    op: dict, copied_outputs: dict[str, dict],
                    stats: ops.TransformStats, leakage_map: dict[str, str]) -> None:
        """按显式文件列表复制到 data/{split}/：用于 MANUAL 子集配方。"""
        raw = op.get("files")
        if not isinstance(raw, dict) or not raw:
            raise RuntimeTaskError(ErrorCode.INVALID_PAYLOAD, "copy-files 缺少 files")
        available = set(keys)
        for split, values in raw.items():
            if not isinstance(values, list):
                raise RuntimeTaskError(ErrorCode.INVALID_PAYLOAD, f"files.{split} 必须是数组")
            for value in values:
                rel = str(value).strip().replace("\\", "/").lstrip("/")
                if not rel or ".." in rel.split("/"):
                    raise RuntimeTaskError(ErrorCode.INVALID_PAYLOAD, f"非法文件: {value}")
                key = src_prefix + rel
                if key not in available:
                    raise RuntimeTaskError(ErrorCode.INVALID_PAYLOAD, f"源文件不存在: {rel}")
                outrel = f"data/{split}/{rel}"
                if outrel in copied_outputs:
                    continue
                local = self._stream_dir / "_copy" / outrel
                local.parent.mkdir(parents=True, exist_ok=True)
                self._storage.download(bucket, key, local)
                rows = self._count_rows(local, rel)
                if ops.format_of(rel) in ops.TEXT_FORMATS:
                    self._scan_text_leakage(local, rel, str(split), stats, leakage_map)
                elif ops.format_of(rel) == "parquet":
                    self._scan_parquet_leakage(local, str(split), stats, leakage_map, rel)
                copied_outputs[outrel] = {"local": local, "size": os.path.getsize(local),
                                          "sha256": sha256_of_file(local), "rowCount": rows}
                stats.splits[str(split)] = stats.splits.get(str(split), 0) + rows
                stats.input_files += 1
                stats.output_rows += rows

    def _copy_directories(self, keys: list[str], src_prefix: str, bucket: str,
                          op: dict, copied_outputs: dict[str, dict],
                          stats: ops.TransformStats, leakage_map: dict[str, str]) -> None:
        """按目录复制到 data/{split}/：用于 DIRECTORY 子集配方。"""
        raw = op.get("directories")
        if not isinstance(raw, dict) or not raw:
            raise RuntimeTaskError(ErrorCode.INVALID_PAYLOAD, "copy-splits 缺少 directories")
        dirs: dict[str, str] = {}
        for split, value in raw.items():
            name = str(value).strip().replace("\\", "/").strip("/")
            if not name or ".." in name.split("/"):
                raise RuntimeTaskError(ErrorCode.INVALID_PAYLOAD, f"非法目录: {value}")
            dirs[str(split)] = name + "/"
        for key in keys:
            rel = key[len(src_prefix):]
            for split, prefix in dirs.items():
                if not rel.startswith(prefix):
                    continue
                suffix = rel[len(prefix):]
                if not suffix:
                    continue
                outrel = f"data/{split}/{suffix}"
                if outrel in copied_outputs:
                    break
                local = self._stream_dir / "_copy" / outrel
                local.parent.mkdir(parents=True, exist_ok=True)
                self._storage.download(bucket, key, local)
                rows = self._count_rows(local, rel)
                if ops.format_of(rel) in ops.TEXT_FORMATS:
                    self._scan_text_leakage(local, rel, split, stats, leakage_map)
                elif ops.format_of(rel) == "parquet":
                    self._scan_parquet_leakage(local, split, stats, leakage_map, rel)
                copied_outputs[outrel] = {"local": local, "size": os.path.getsize(local),
                                          "sha256": sha256_of_file(local), "rowCount": rows}
                stats.splits[split] = stats.splits.get(split, 0) + rows
                stats.input_files += 1
                stats.output_rows += rows
                break

    @staticmethod
    def _track_leakage(line: str, split: str, stats: ops.TransformStats,
                       leakage_map: dict[str, str], rel: str,
                       structured: bool = True) -> None:
        """记录文本行跨 split 重复（JSONL 按规范化内容，其他按原行）。"""
        try:
            h = ops.line_hash(line, structured=structured)
        except Exception:  # noqa: BLE001
            return
        prev = leakage_map.get(h)
        if prev is not None and prev != split:
            stats.leakage_rows += 1
            if len(stats.leakage_samples) < 10:
                stats.leakage_samples.append({"sha256": h, "splits": [prev, split],
                                              "files": [rel]})
        else:
            leakage_map[h] = split

    @staticmethod
    def _track_row_leakage(row: dict, split: str, stats: ops.TransformStats,
                           leakage_map: dict[str, str], rel: str) -> None:
        """记录 Parquet 行跨 split 重复。"""
        text = json.dumps(row, ensure_ascii=False, sort_keys=True, separators=(",", ":"))
        h = hashlib.sha256(text.encode("utf-8")).hexdigest()
        prev = leakage_map.get(h)
        if prev is not None and prev != split:
            stats.leakage_rows += 1
            if len(stats.leakage_samples) < 10:
                stats.leakage_samples.append({"sha256": h, "splits": [prev, split],
                                              "files": [rel]})
        else:
            leakage_map[h] = split

    def _scan_parquet_leakage(self, local: Path, split: str, stats: ops.TransformStats,
                              leakage_map: dict[str, str], rel: str) -> None:
        try:
            import pyarrow.parquet as pq
        except ImportError:
            return
        pf = pq.ParquetFile(local)
        for batch in pf.iter_batches(batch_size=8192):
            for row in batch.to_pylist():
                self._track_row_leakage(row, split, stats, leakage_map, rel)

    def _scan_text_leakage(self, local: Path, rel: str, split: str,
                           stats: ops.TransformStats,
                           leakage_map: dict[str, str]) -> None:
        fmt = ops.format_of(rel)
        structured = fmt == "jsonl"
        first = True
        with open(local, encoding="utf-8", errors="ignore") as fh:
            for line in fh:
                if not line.strip():
                    continue
                if fmt in ("csv", "tsv") and first:
                    first = False
                    continue
                first = False
                self._track_leakage(line, split, stats, leakage_map, rel, structured)

    @staticmethod
    def _count_rows(local: Path, rel: str) -> int:
        """复制文件的行数：文本按行，parquet 读 footer，媒体计 0。"""
        fmt = ops.format_of(rel)
        if fmt == "parquet":
            try:
                import pyarrow.parquet as pq
            except ImportError as ex:
                raise RuntimeTaskError(
                    ErrorCode.MODEL_FORMAT_UNSUPPORTED,
                    "parquet 目录物化需要 pyarrow（DATASET_TRANSFORMER_PARQUET=true）") from ex
            return pq.ParquetFile(local).metadata.num_rows
        if fmt in ops.TEXT_FORMATS:
            with open(local, encoding="utf-8", errors="ignore") as fh:
                n = sum(1 for line in fh if line.strip())
            if fmt in ("csv", "tsv"):
                n = max(0, n - 1)
            return n
        return 0

    def _expand_archive(self, bucket: str, key: str, rel: str, staging: Path,
                        outputs: dict[str, list[str]], stats: ops.TransformStats) -> None:
        """解压压缩包并把其中的文本文件纳入处理（写入 staging 后读取）。"""
        local = staging / rel
        local.parent.mkdir(parents=True, exist_ok=True)
        self._storage.download(bucket, key, local)
        try:
            extracted = ops.decompress_archive(local, staging / "_extract" / rel)
        except ValueError as ex:
            stats.skipped.append(f"{rel}: {ex}")
            return
        for path in extracted:
            inner = path.name
            fmt = ops.format_of(inner)
            if fmt not in ops.TEXT_FORMATS:
                stats.skipped.append(f"{rel}!{inner}: non-text")
                continue
            text = ops.normalize_text(path.read_text(encoding="utf-8", errors="ignore"))
            outputs.setdefault(inner, []).extend(
                [ln for ln in text.split("\n") if ln.strip()])

    def _process_file(self, bucket: str, key: str, rel: str, spec, op_names: list[str],
                      tgt_fmt: str | None, ratios: dict, order: list[str],
                      outputs: dict[str, list[str]], passthrough: dict[str, dict],
                      copied_outputs: dict[str, dict], stats: ops.TransformStats,
                      stream_outputs: dict[str, Path], split_offset: int,
                      mixed: bool, media_rels: set[str],
                      media_keys: dict[str, str],
                      media_by_name: dict[str, list[str]],
                      leakage_map: dict[str, str]) -> int:
        """处理单个源文件：采样(可流式)/文本管线/非文本引用；返回 split 行偏移增量。"""
        fmt = ops.format_of(rel)
        if "sample" in op_names and set(op_names) <= {"sample", "split"} and fmt in ops.TEXT_FORMATS:
            return self._stream_sample_file(bucket, key, rel, spec, op_names, ratios, order,
                                            stream_outputs, stats, split_offset)
        if fmt == "parquet" and "split" in op_names and set(op_names) <= {"split"}:
            return self._split_parquet_file(bucket, key, rel, ratios, order,
                                            stream_outputs, stats, split_offset, leakage_map)
        if fmt == "parquet" and op_names == ["sample"]:
            self._stream_sample_parquet(bucket, key, rel, spec, stream_outputs, stats)
            return 0
        size = self._storage.object_size(bucket, key)
        stats.input_files += 1
        if fmt not in ops.TEXT_FORMATS:
            if "split" in op_names:
                # 训练版本 split：媒体文件复制到 data/{split}/，确保训练前缀自包含
                name = ops.split_of(split_offset, ratios, order)
                if name == _UNUSED:
                    return 1
                outrel = f"data/{name}/{rel}"
                local = self._stream_dir / "_copy" / outrel
                local.parent.mkdir(parents=True, exist_ok=True)
                self._storage.download(bucket, key, local)
                copied_outputs[outrel] = {"local": local, "size": os.path.getsize(local),
                                          "sha256": sha256_of_file(local)}
                stats.splits[name] = stats.splits.get(name, 0) + 1
                stats.output_rows += 1
                return 1
            # 非 split 派生：保留引用（不复制，由血缘守卫保护源对象）
            passthrough[rel] = {"reference": True, "sourceBucket": bucket,
                                "sourceObjectKey": key, "size": size}
            return 0
        if size > self._settings.max_file_bytes:
            stats.skipped.append(f"{rel}: too large ({size})")
            return 0
        text = self._storage.get_bytes(bucket, key, 0, size).decode("utf-8", errors="ignore")
        lines = [ln for ln in ops.normalize_text(text).split("\n") if ln.strip()]
        structured = fmt in ops.STRUCTURED
        lines = ops.apply_line_ops(lines, set(op_names), structured, stats)
        sample_op = next((o for o in spec.operations if o.get("type") == "sample"), None)
        if "sample" in op_names and sample_op:
            before = len(lines)
            lines = ops.sample_lines(lines, sample_op.get("mode", "ratio"),
                                     int(sample_op.get("count", 0) or 0),
                                     float(sample_op.get("ratio", 0.1) or 0.1),
                                     int(sample_op.get("seed", 42) or 42))
            stats.sampled += max(0, before - len(lines))
        out_fmt = fmt
        if tgt_fmt:
            lines, out_fmt = ops.convert(lines, fmt, tgt_fmt)
            stats.converted.append(f"{rel}->{out_fmt}")
        base = rel.rsplit("/", 1)[-1]
        if tgt_fmt:
            base = base.rsplit(".", 1)[0] + "." + ("csv" if out_fmt == "csv" else "jsonl")
        if "split" in op_names:
            if tgt_fmt:
                out_rel = (rel.rsplit("/", 1)[0] + "/" + base) if "/" in rel else base
            else:
                out_rel = rel
            for idx, ln in enumerate(lines):
                name = ops.split_of(split_offset + idx, ratios, order)
                if name == _UNUSED:
                    continue
                stats.splits[name] = stats.splits.get(name, 0) + 1
                if fmt in ops.TEXT_FORMATS:
                    self._track_leakage(ln, name, stats, leakage_map, out_rel,
                                        structured=fmt == "jsonl")
                outputs.setdefault(f"data/{name}/{out_rel}", []).append(ln)
                if mixed and fmt in ("jsonl", "json"):
                    self._copy_row_media(bucket, ln, name, copied_outputs,
                                         media_rels, media_keys, media_by_name)
            return len(lines)
        outputs.setdefault(base, []).extend(lines)
        return 0

    def _stream_sample_file(self, bucket: str, key: str, rel: str, spec, op_names: list[str],
                            ratios: dict, order: list[str], stream_outputs: dict[str, Path],
                            stats: ops.TransformStats, split_offset: int) -> int:
        """流式采样：边读边写临时文件（O(k)/O(1) 内存），避免整文件入内存。"""
        op = next((o for o in spec.operations if o.get("type") == "sample"), {})
        mode = op.get("mode", "ratio")
        seed = int(op.get("seed", 42) or 42)
        base = rel.rsplit("/", 1)[-1]
        out_rel = rel
        stats.input_files += 1
        src_lines = (ln for ln in self._storage.iter_lines(bucket, key) if ln.strip())
        if mode == "count":
            k = int(op.get("count", 0) or 0)
            sampled = iter(ops.reservoir_sample(src_lines, k, seed))
        else:
            sampled = ops.bernoulli_ratio(src_lines, float(op.get("ratio", 0.1) or 0.1), seed)
        written = 0
        processed = 0
        for idx, ln in enumerate(sampled):
            processed += 1
            if "split" in op_names:
                name = ops.split_of(split_offset + idx, ratios, order)
                if name == _UNUSED:
                    continue
                stats.splits[name] = stats.splits.get(name, 0) + 1
                outrel = f"data/{name}/{out_rel}"
            else:
                outrel = base
            path = stream_outputs.get(outrel)
            if path is None:
                path = self._stream_dir / outrel
                path.parent.mkdir(parents=True, exist_ok=True)
                stream_outputs[outrel] = path
            with open(path, "a", encoding="utf-8") as fh:
                fh.write(ln + "\n")
            written += 1
        stats.sampled += written
        stats.output_rows += written
        return processed

    def _split_parquet_file(self, bucket: str, key: str, rel: str, ratios: dict,
                            order: list[str], stream_outputs: dict[str, Path],
                            stats: ops.TransformStats, split_offset: int,
                            leakage_map: dict[str, str]) -> int:
        """Parquet split：按批读取并写入 data/{split}/{rel}，全局行游标。"""
        try:
            import pyarrow as pa
            import pyarrow.parquet as pq
        except ImportError as ex:
            raise RuntimeTaskError(
                ErrorCode.MODEL_FORMAT_UNSUPPORTED,
                "parquet split 需要 pyarrow（DATASET_TRANSFORMER_PARQUET=true）") from ex
        local_in = self._stream_dir / (rel.replace("/", "_") + ".in.pq")
        self._storage.download(bucket, key, local_in)
        pf = pq.ParquetFile(local_in)
        writers: dict[str, pq.ParquetWriter] = {}
        paths: dict[str, Path] = {}
        idx = 0
        try:
            for batch in pf.iter_batches(batch_size=8192):
                buckets: dict[str, list[dict]] = {}
                for row in batch.to_pylist():
                    name = ops.split_of(split_offset + idx, ratios, order)
                    idx += 1
                    if name == _UNUSED:
                        continue
                    self._track_row_leakage(row, name, stats, leakage_map, rel)
                    stats.splits[name] = stats.splits.get(name, 0) + 1
                    buckets.setdefault(name, []).append(row)
                for name, rows in buckets.items():
                    outrel = f"data/{name}/{rel}"
                    writer = writers.get(outrel)
                    if writer is None:
                        out_path = self._stream_dir / outrel
                        out_path.parent.mkdir(parents=True, exist_ok=True)
                        writer = pq.ParquetWriter(out_path, pf.schema_arrow)
                        writers[outrel] = writer
                        paths[outrel] = out_path
                    writer.write_table(pa.Table.from_pylist(rows, schema=pf.schema_arrow))
        finally:
            for writer in writers.values():
                writer.close()
            try:
                local_in.unlink()
            except OSError:
                pass
        stream_outputs.update(paths)
        stats.input_files += 1
        stats.input_rows += idx
        stats.output_rows += idx
        return idx

    def _stream_sample_parquet(self, bucket: str, key: str, rel: str, spec,
                               stream_outputs: dict[str, Path], stats: ops.TransformStats) -> None:
        """Parquet 采样：按批流式读、采样后写 Parquet（pyarrow）；O(1)/O(k) 内存。"""
        import random
        import pyarrow as pa
        import pyarrow.parquet as pq
        op = next((o for o in spec.operations if o.get("type") == "sample"), {})
        mode = op.get("mode", "ratio")
        seed = int(op.get("seed", 42) or 42)
        base = rel.rsplit("/", 1)[-1]
        local_in = self._stream_dir / (rel.replace("/", "_") + ".in.pq")
        self._storage.download(bucket, key, local_in)
        pf = pq.ParquetFile(local_in)
        out_rel = base
        out_path = self._stream_dir / out_rel
        out_path.parent.mkdir(parents=True, exist_ok=True)
        writer = pq.ParquetWriter(out_path, pf.schema_arrow)
        rng = random.Random(seed)
        written = 0
        try:
            if mode == "count":
                k = int(op.get("count", 0) or 0)
                buf: list[dict] = []
                seen = 0
                for batch in pf.iter_batches(batch_size=8192):
                    for row in batch.to_pylist():
                        seen += 1
                        if len(buf) < k:
                            buf.append(row)
                        else:
                            j = rng.randint(0, seen - 1)
                            if j < k:
                                buf[j] = row
                if buf:
                    writer.write_table(pa.Table.from_pylist(buf, schema=pf.schema_arrow))
                    written = len(buf)
            else:
                ratio = float(op.get("ratio", 0.1) or 0.1)
                for batch in pf.iter_batches(batch_size=8192):
                    rows = [r for r in batch.to_pylist() if rng.random() < ratio]
                    if rows:
                        writer.write_table(pa.Table.from_pylist(rows, schema=pf.schema_arrow))
                        written += len(rows)
        finally:
            writer.close()
            try:
                local_in.unlink()
            except OSError:
                pass
        stream_outputs[out_rel] = out_path
        stats.input_files += 1
        stats.output_rows += written
        stats.sampled += written

    def _copy_row_media(self, bucket: str, line: str, split: str,
                        copied_outputs: dict[str, dict], media_rels: set[str],
                        media_keys: dict[str, str],
                        media_by_name: dict[str, list[str]]) -> None:
        """按 JSONL 行引用复制媒体到同一 split，保证训练前缀自包含。"""
        try:
            obj = json.loads(line)
        except Exception:  # noqa: BLE001
            return
        for ref in self._string_values(obj):
            rel = self._resolve_media_rel(ref, media_rels, media_by_name)
            if rel is None:
                continue
            outrel = f"data/{split}/{rel}"
            if outrel in copied_outputs:
                continue
            local = self._stream_dir / "_media" / outrel
            local.parent.mkdir(parents=True, exist_ok=True)
            self._storage.download(bucket, media_keys[rel], local)
            copied_outputs[outrel] = {"local": local, "size": os.path.getsize(local),
                                      "sha256": sha256_of_file(local), "rowCount": 0}

    @staticmethod
    def _string_values(node: Any) -> list[str]:
        """递归收集 JSON 中的字符串值（媒体引用可能嵌套在列表中）。"""
        if isinstance(node, str):
            return [node]
        if isinstance(node, list):
            out: list[str] = []
            for item in node:
                out.extend(DatasetTransformHandler._string_values(item))
            return out
        if isinstance(node, dict):
            out = []
            for item in node.values():
                out.extend(DatasetTransformHandler._string_values(item))
            return out
        return []

    @staticmethod
    def _resolve_media_rel(ref: str, media_rels: set[str],
                          media_by_name: dict[str, list[str]]) -> str | None:
        """把 JSONL 引用解析为源媒体相对路径。"""
        s = str(ref).strip().replace("\\", "/")
        while s.startswith("./"):
            s = s[2:]
        if s in media_rels:
            return s
        candidates = media_by_name.get(s.rsplit("/", 1)[-1].lower(), [])
        return candidates[0] if len(candidates) == 1 else None

    @staticmethod
    def _files_checksum(entries: list[dict]) -> str:
        """文件元数据校验和：path/size/sha256/rowCount 的稳定文本摘要。"""
        rows = []
        for e in sorted(entries, key=lambda x: str(x.get("path", ""))):
            rows.append("\t".join([
                str(e.get("path", "")),
                str(e.get("size") or 0),
                str(e.get("sha256") or ""),
                "" if e.get("rowCount") is None else str(e.get("rowCount")),
            ]))
        return hashlib.sha256(("\n".join(rows) + "\n").encode("utf-8")).hexdigest()

    def _write_artifacts(self, bucket: str, prefix: str, outputs: dict[str, list[str]],
                         passthrough: dict[str, dict], copied_outputs: dict[str, dict],
                         stream_outputs: dict[str, Path], stats: ops.TransformStats, spec,
                         task_id: str) -> None:
        """写派生清单（含 sha256/objectKey）、训练版本 manifest 与处理报告。"""
        entries = []
        for rel, lines in outputs.items():
            body = ("\n".join(lines) + "\n").encode("utf-8") if lines else b""
            entries.append({"path": rel, "size": len(body), "objectKey": prefix + rel,
                            "sha256": hashlib.sha256(body).hexdigest(), "rowCount": len(lines)})
        for rel, ref in passthrough.items():
            entries.append({"path": rel, "size": ref.get("size"), "reference": True,
                            "sourceBucket": ref.get("sourceBucket"),
                            "sourceObjectKey": ref.get("sourceObjectKey")})
        for rel, copied in copied_outputs.items():
            entries.append({"path": rel, "size": copied["size"], "objectKey": prefix + rel,
                            "sha256": copied["sha256"],
                            "rowCount": copied.get("rowCount", 1)})
        for rel, path in stream_outputs.items():
            if str(path).endswith(".parquet"):
                import pyarrow.parquet as pq
                rows = pq.ParquetFile(path).metadata.num_rows
            else:
                with open(path, encoding="utf-8") as fh:
                    rows = sum(1 for _ in fh)
            entries.append({"path": rel, "size": os.path.getsize(path), "objectKey": prefix + rel,
                            "sha256": sha256_of_file(path), "rowCount": rows})
        self._storage.put_bytes(bucket, prefix + "_manifest.json", _dumps(entries))
        manifest = {
            "schemaVersion": 1,
            "datasetId": str(spec.datasetId),
            "sourceVersion": spec.version,
            "sourceStoragePrefix": spec.storagePrefix,
            "dataRoot": "data/",
            "splits": {},
            "files": entries,
            "leakage": {
                "rowCount": stats.leakage_rows,
                "samples": stats.leakage_samples,
            },
        }
        for name, rows in (stats.splits or {}).items():
            split_prefix = f"data/{name}/"
            split_files = [e for e in entries if str(e.get("path", "")).startswith(split_prefix)]
            if split_files:
                manifest["splits"][name] = {
                    "rowCount": rows,
                    "files": [
                        {"path": e["path"], "size": e.get("size"),
                         "sha256": e.get("sha256"), "objectKey": e.get("objectKey"),
                         "rowCount": e.get("rowCount")}
                        for e in split_files
                    ],
                }
        manifest["manifestChecksumAlgorithm"] = "sha256-files-v1"
        manifest["manifestChecksum"] = self._files_checksum(entries)
        self._storage.put_bytes(bucket, prefix + "manifest.json", _dumps(manifest))
        report = {
            "tool": "dataset-transformer", "toolVersion": "0.1.0",
            "ops": stats.ops, "inputFiles": stats.input_files, "outputFiles": stats.output_files,
            "inputRows": stats.input_rows, "outputRows": stats.output_rows,
            "dedupRemoved": stats.dedup_removed, "piiMasked": stats.pii_masked,
            "splits": stats.splits, "leakageRows": stats.leakage_rows,
            "converted": stats.converted, "skipped": stats.skipped,
        }
        self._storage.put_bytes(bucket, prefix + "_transform/" + task_id + "/report.json", _dumps(report))
