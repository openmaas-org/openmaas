# AI-MaaS - AI Model as a Service Platform
# Copyright (c) 2026 清如许 <solomonxu@163.com>
# SPDX-License-Identifier: Apache-2.0

"""TASK_ASSIGN / TASK_CANCEL 业务编排：拉取数据集并上传 MinIO。

大文件走「流式分片直传」：边下边传 MinIO，不落本地盘；断点续传状态存放在
MinIO 侧车对象，天然支持跨主机续传；完成后按源端 sha256 校验。
"""

from __future__ import annotations

import asyncio
import hashlib
import json
import logging
import threading
import time
from pathlib import Path
from typing import Any, Callable

from maas_runtime.protocol import ErrorCode, RunningTask, WsPayloads
from maas_runtime.progress import ProgressReporter
from maas_runtime.storage import MinioStorage
from dataset_importer.fetcher import DatasetFetcher
from dataset_importer.settings import ImporterSettings

logger = logging.getLogger(__name__)


class ImportTaskHandler:
    """数据集导入任务处理器：实现 SDK 的 RuntimeTaskHandler 契约。"""

    def __init__(self, connector: Any, settings: ImporterSettings, storage: MinioStorage,
                 fetcher: DatasetFetcher | dict[str, DatasetFetcher]) -> None:
        self._connector = connector
        self._settings = settings
        self._storage = storage
        # 支持按来源注入多个抓取器（hf / modelscope）；单一抓取器时对所有来源生效
        self._fetchers: dict[str, DatasetFetcher] = (
            fetcher if isinstance(fetcher, dict) else {"*": fetcher})
        self._running: dict[str, asyncio.Event] = {}
        self._pause: set[str] = set()
        # 重派「停旧启新」中被取代的旧执行：抑制其上报名义为用户取消的终态，
        # 否则会把刚重试为 pending 的任务误置 cancelled（与 model-puller 一致）。
        self._superseded: set[str] = set()
        self._supported_sources = ("hf", "modelscope", "http", "local", "sftp")

    def _fetcher_for(self, source: str) -> DatasetFetcher:
        """按来源选择抓取器（无专用时回退通配）。"""
        return self._fetchers.get(source) or self._fetchers["*"]

    async def on_assign(self, ctx: Any) -> None:
        """受理任务：校验、ACK、异步执行；重复 taskId 直接拒绝。"""
        spec = WsPayloads.PullSpec.model_validate(ctx.spec)
        logger.info(
            "[IMPORTER TASK ASSIGN] taskId=%s source=%s repoId=%s revision=%s files=%s targetUri=%s",
            ctx.task_id, spec.source, spec.repoId, spec.revision, spec.files, spec.targetUri)
        if ctx.task_id in self._running:
            # 暂停后恢复：同一任务重新下发 → 停旧启新（后台执行，不阻塞读循环）
            logger.info("[IMPORTER TASK RESTART] taskId=%s reason=reassign", ctx.task_id)
            await self._connector.report_ack(ctx.task_id, True)
            asyncio.create_task(self._restart(ctx, spec))
            return
        if spec.source not in self._supported_sources:
            await self._connector.report_ack(ctx.task_id, False,
                                             f"source not supported: {spec.source}")
            return
        await self._connector.report_ack(ctx.task_id, True)
        self._running[ctx.task_id] = asyncio.Event()
        asyncio.create_task(self._execute(ctx, spec, self._running[ctx.task_id]))

    async def _restart(self, ctx: Any, spec: Any) -> None:
        """等待旧执行退出后，以新事件重新开始（同 taskId 恢复）。"""
        old = self._running.get(ctx.task_id)
        if old is not None:
            self._superseded.add(ctx.task_id)
            old.set()
        for _ in range(600):
            if ctx.task_id not in self._running:
                break
            await asyncio.sleep(0.1)
        if ctx.task_id in self._running:
            logger.warning("[IMPORTER TASK RESTART] taskId=%s old still running, force restart",
                           ctx.task_id)
        self._superseded.discard(ctx.task_id)
        self._running[ctx.task_id] = asyncio.Event()
        await self._execute(ctx, spec, self._running[ctx.task_id])

    async def on_cancel(self, task_id: str, reason: str) -> None:
        """触发停止事件：暂停（保留断点，不上报终态）与取消（上报 cancelled）语义不同。"""
        event = self._running.get(task_id)
        if event is not None:
            if reason and "paus" in reason.lower():
                self._pause.add(task_id)
                logger.info("[IMPORTER TASK PAUSE] taskId=%s reason=%s", task_id, reason)
            else:
                logger.info("[IMPORTER TASK CANCEL] taskId=%s reason=%s", task_id, reason)
            event.set()

    def running_tasks(self) -> list[RunningTask]:
        """在途任务快照，供 NODE_REGISTER 重连对账。"""
        return [RunningTask(taskId=task_id, status="running", progress=0)
                for task_id in self._running]

    async def _execute(self, ctx: Any, spec: WsPayloads.PullSpec,
                       cancel: asyncio.Event) -> None:
        """执行并统一上报终态（``import_timeout_s`` 为 0 表示不限制时长）。"""
        timeout = self._settings.import_timeout_s
        try:
            if timeout and timeout > 0:
                await asyncio.wait_for(self._run(ctx, spec, cancel), timeout)
            else:
                await self._run(ctx, spec, cancel)
        except asyncio.CancelledError:
            if ctx.task_id in self._pause:
                # 暂停：保留断点，不上报终态（后端已置 PAUSED；恢复时凭同 taskId 重派续传）
                logger.info("[IMPORTER TASK PAUSED] taskId=%s (no terminal result)", ctx.task_id)
            elif ctx.task_id in self._superseded:
                # 重派停旧启新：旧执行不上报终态，避免误置刚重试的任务为 cancelled
                logger.info("[IMPORTER TASK SUPERSEDED] taskId=%s (no terminal result)", ctx.task_id)
            else:
                logger.info("[IMPORTER REPORT RESULT] taskId=%s status=cancelled", ctx.task_id)
                await self._connector.report_result(ctx.task_id, "cancelled")
        except asyncio.TimeoutError:
            logger.error("[IMPORTER REPORT ERROR] taskId=%s timeout=%ss", ctx.task_id, timeout)
            await self._connector.report_error(
                ctx.task_id, ErrorCode.INTERNAL_ERROR, f"import timeout after {timeout}s")
        except Exception as exc:  # noqa: BLE001 - 兜底为可重试的导入失败
            logger.exception("[IMPORTER REPORT ERROR] taskId=%s errorCode=%s errorMessage=%s",
                             ctx.task_id, ErrorCode.INTERNAL_ERROR, str(exc))
            await self._connector.report_error(
                ctx.task_id, ErrorCode.INTERNAL_ERROR, str(exc) or type(exc).__name__)
        finally:
            # 仅当仍是本次执行的事件时移除，避免恢复后的新执行被旧执行误删
            if self._running.get(ctx.task_id) is cancel:
                self._running.pop(ctx.task_id, None)
            self._pause.discard(ctx.task_id)
            self._superseded.discard(ctx.task_id)

    async def _run(self, ctx: Any, spec: WsPayloads.PullSpec,
                   cancel: asyncio.Event) -> None:
        """导入全流程：列清单 → 小文件落盘/大文件直传 → 写清单 → 上报成功。"""
        fetcher = self._fetcher_for(spec.source)
        staging_dir = self._settings.staging_dir / str(ctx.task_id)
        staging_dir.mkdir(parents=True, exist_ok=True)
        # 同步阻塞调用放入线程，避免占住事件循环导致心跳停发被判离线
        files = await asyncio.to_thread(
            fetcher.list_files, spec.repoId, spec.revision, spec.files)
        if not files:
            raise RuntimeError(f"empty file list for dataset {spec.repoId}")
        bucket, key_prefix = MinioStorage.parse_uri(spec.targetUri)
        await asyncio.to_thread(self._storage.ensure_bucket, bucket)
        total_files = len(files)
        total_bytes = sum(size for _, size in files)
        await self._prefetch_hashes(fetcher, spec, files)
        logger.info("[IMPORTER FILES] taskId=%s source=%s repoId=%s revision=%s fileCount=%s "
                    "totalBytes=%s",
                    ctx.task_id, spec.source, spec.repoId, spec.revision, total_files, total_bytes)
        entries, uploaded, samples = await self._pipeline(
            ctx, fetcher, spec, staging_dir, bucket, key_prefix, files, cancel)
        checksum = await self._write_manifest(bucket, key_prefix, entries)
        logger.info("[IMPORTER REPORT RESULT] taskId=%s status=succeeded fileCount=%s "
                    "sizeBytes=%s sampleCount=%s checksum=%s",
                    ctx.task_id, total_files, uploaded, samples, checksum)
        await self._connector.report_result(
            ctx.task_id, "succeeded", output_uri=spec.targetUri, checksum=checksum,
            size_bytes=uploaded, metrics={"sampleCount": samples, "fileCount": total_files})

    async def _prefetch_hashes(self, fetcher: DatasetFetcher, spec: WsPayloads.PullSpec,
                               files: list[tuple[str, int]]) -> None:
        """为大文件预取源端 sha256（抓取器支持时；失败静默退化为大小校验）。"""
        loader = getattr(fetcher, "load_hashes", None)
        if not callable(loader):
            return
        threshold = self._settings.large_file_threshold_bytes
        large = [rel for rel, size in files if size >= threshold]
        if not large:
            return
        try:
            await asyncio.to_thread(loader, spec.repoId, spec.revision, large)
        except Exception as ex:  # noqa: BLE001 - 哈希非必需
            logger.warning("[IMPORTER HASHES] prefetch failed: %s", str(ex)[:200])

    async def _pipeline(self, ctx: Any, fetcher: DatasetFetcher, spec: WsPayloads.PullSpec,
                        staging_dir: Path, bucket: str, key_prefix: str,
                        files: list[tuple[str, int]],
                        cancel: asyncio.Event) -> tuple[list[dict], int, int]:
        """滑动窗口并发：每 worker 独立处理一个文件，无批屏障拖尾。

        大文件流式分片直传（不落盘），小文件落盘后单次上传；进度由后台 ticker 节流上报。
        """
        total_files = len(files)
        total_bytes = sum(size for _, size in files)
        concurrency = max(1, self._settings.download_concurrency)
        threshold = self._settings.large_file_threshold_bytes
        queue: asyncio.Queue[tuple[str, int]] = asyncio.Queue()
        for item in files:
            queue.put_nowait(item)
        entries: list[dict] = []
        lock = threading.Lock()
        state = {"samples": 0}
        loop = asyncio.get_running_loop()
        # 字节驱动进度：累计已上传字节（含续传复用），速率排除复用，完成对齐总量。
        progress = ProgressReporter(self._connector, ctx.task_id, total_bytes, total_files,
                                    self._settings.progress_throttle_s)
        await progress.set_phase("uploading")
        logger.info("[IMPORTER PIPELINE START] taskId=%s fileCount=%s totalBytes=%s "
                    "concurrency=%s largeThreshold=%s",
                    ctx.task_id, total_files, total_bytes, concurrency, threshold)

        def bump(rel: str, nbytes: int) -> None:
            """累加已上传字节（线程安全；调度到事件循环上报）。"""
            asyncio.run_coroutine_threadsafe(progress.add_bytes(nbytes, rel), loop)

        def seed(rel: str, resumed_bytes: int) -> None:
            """把续传已传分片字节计入进度（线程安全）。"""
            progress.seed_resumed(resumed_bytes, rel)

        def finish(rel: str, size: int) -> None:
            """标记单文件完成（线程安全）：附对象 key 与源端 sha256（缺失为 null）。"""
            with lock:
                entries.append({"path": rel, "size": size,
                                "objectKey": key_prefix + rel,
                                "sha256": _expected_hash(fetcher, rel)})
            asyncio.run_coroutine_threadsafe(progress.complete_file(rel), loop)

        async def worker() -> None:
            while True:
                if cancel.is_set():
                    raise asyncio.CancelledError()
                try:
                    rel, size = queue.get_nowait()
                except asyncio.QueueEmpty:
                    return
                progress.file_start(rel, size)
                if size >= threshold:
                    await asyncio.to_thread(
                        self._stream_upload, fetcher, spec, bucket, key_prefix, rel, size,
                        lambda n: bump(rel, n), lambda n: seed(rel, n), cancel)
                else:
                    await self._small_upload(ctx, fetcher, spec, staging_dir, bucket, key_prefix,
                                             rel, size, state, lock, lambda n: bump(rel, n))
                finish(rel, size)

        try:
            await asyncio.gather(*[worker() for _ in range(concurrency)])
        finally:
            while not queue.empty():
                queue.get_nowait()
        await progress.finalize()
        logger.info("[IMPORTER PIPELINE COMPLETE] taskId=%s fileCount=%s totalBytes=%s",
                    ctx.task_id, total_files, total_bytes)
        return entries, total_bytes, state["samples"]

    async def _small_upload(self, ctx: Any, fetcher: DatasetFetcher, spec: WsPayloads.PullSpec,
                            staging_dir: Path, bucket: str, key_prefix: str, rel: str, size: int,
                            state: dict, lock: threading.Lock,
                            bump: Callable[[int], None]) -> None:
        """小文件：下载到本地暂存后单次上传并删除（体积小，可接受落盘）。"""
        path = await asyncio.to_thread(self._fetch_one, fetcher, spec, staging_dir, rel, size)
        if state["samples"] == 0 and path.suffix.lower() in _SAMPLE_SUFFIXES:
            state["samples"] = await asyncio.to_thread(_count_sample_file, path)
        await asyncio.to_thread(self._storage.upload, bucket, key_prefix + rel, path)
        path.unlink(missing_ok=True)
        bump(size)

    # ---- 大文件流式分片直传 + 断点续传 + 校验 ----

    def _stream_upload(self, fetcher: DatasetFetcher, spec: WsPayloads.PullSpec, bucket: str,
                       key_prefix: str, rel: str, size: int,
                       bump: Callable[[int], None], seed: Callable[[int], None],
                       cancel: asyncio.Event | None = None) -> None:
        """带重试的大文件直传：每次失败保留侧车状态，下次从中断分片续传。"""
        attempts = max(1, self._settings.file_max_retries)
        last: Exception | None = None
        for attempt in range(1, attempts + 1):
            try:
                self._stream_upload_once(fetcher, spec, bucket, key_prefix, rel, size, bump, seed, cancel)
                return
            except Exception as ex:  # noqa: BLE001 - 单文件重试
                last = ex
                logger.warning("[IMPORTER FILE RETRY] rel=%s attempt=%s/%s err=%s",
                               rel, attempt, attempts, str(ex)[:200])
                if attempt < attempts:
                    time.sleep(min(30.0, 2.0 * attempt))
        raise last if last is not None else RuntimeError(f"stream upload failed: {rel}")

    def _stream_upload_once(self, fetcher: DatasetFetcher, spec: WsPayloads.PullSpec,
                            bucket: str, key_prefix: str, rel: str, size: int,
                            bump: Callable[[int], None], seed: Callable[[int], None],
                            cancel: asyncio.Event | None = None) -> None:
        """单次直传：恢复/收养分片 → 流式补齐（边传边算 sha256）→ 完成 → 校验。"""
        part_size = max(5 * 1024 * 1024, self._settings.part_size_bytes)
        object_name = key_prefix + rel
        state_key = self._resume_key(key_prefix, rel)
        state = self._storage.get_json(bucket, state_key) or {}
        upload_id = state.get("uploadId")
        parts: dict[int, str] = {}
        if upload_id:
            try:
                parts = self._storage.list_parts(bucket, object_name, upload_id)
            except Exception:  # noqa: BLE001 - uploadId 失效：尝试收养现存未完成上传
                upload_id = None
                parts = {}
        if not upload_id:
            adopted = self._adopt_upload(bucket, object_name)
            if adopted:
                try:
                    parts = self._storage.list_parts(bucket, object_name, adopted)
                    upload_id = adopted
                    logger.info("[IMPORTER ADOPT UPLOAD] rel=%s uploadId=%s reusedParts=%s",
                                rel, adopted, len(parts))
                except Exception:  # noqa: BLE001 - 收养失败则新建
                    upload_id = None
                    parts = {}
        if not upload_id:
            upload_id = self._storage.initiate_multipart(bucket, object_name)
            parts = {}
        # 侧车始终刷新（覆盖收养/新建），保证下次可续传
        self._storage.put_bytes(bucket, state_key, json.dumps(
            {"uploadId": upload_id, "size": size, "partSize": part_size}).encode("utf-8"))
        total_parts = (size + part_size - 1) // part_size
        part_number, offset = self._resume_offset(parts, part_size, total_parts, size)
        if offset > 0:
            seed(offset)  # 续传已传分片计入已上传量（速率排除）
        digest: str | None = None
        if offset < size:
            digest = self._stream_parts(fetcher, spec, bucket, object_name, upload_id, rel, part_size,
                                        part_number, offset, parts, bump, cancel)
        self._storage.complete_multipart(bucket, object_name, upload_id, parts)
        expected = _expected_hash(fetcher, rel)
        if digest and expected:
            if digest.lower() != expected.lower():
                self._storage.remove(bucket, object_name)
                raise RuntimeError(f"sha256 mismatch for {rel}: {digest} != {expected}")
            logger.info("[IMPORTER VERIFY] rel=%s sha256 on-the-fly ok", rel)
        else:
            # 无法边传边算（续传起点>0）或源未提供 sha256 → 回退对象校验（读 MinIO）
            self._verify(fetcher, bucket, object_name, rel, size)
        self._storage.remove(bucket, state_key)

    def _adopt_upload(self, bucket: str, object_name: str) -> str | None:
        """收养该对象仍存在的未完成分片上传（best-effort）。"""
        adopt = getattr(self._storage, "adopt_upload", None)
        if not callable(adopt):
            return None
        try:
            return adopt(bucket, object_name)
        except Exception:  # noqa: BLE001
            return None

    def _stream_parts(self, fetcher: DatasetFetcher, spec: WsPayloads.PullSpec, bucket: str,
                      object_name: str, upload_id: str, rel: str, part_size: int,
                      part_number: int, offset: int, parts: dict[int, str],
                      bump: Callable[[int], None], cancel: asyncio.Event | None = None) -> str | None:
        """从 ``offset`` 打开 Range 流，按分片边收边传；``offset==0`` 时边传边算 sha256。"""
        response = fetcher.open_download(spec.repoId, spec.revision, rel, offset)
        if response is None:  # 416：已到末尾，直接完成
            return None
        digest = hashlib.sha256() if offset == 0 else None
        buffer = bytearray()
        try:
            for chunk in response.iter_bytes(1024 * 1024):
                if cancel is not None and cancel.is_set():
                    raise asyncio.CancelledError()
                buffer.extend(chunk)
                while len(buffer) >= part_size:
                    data = bytes(buffer[:part_size])
                    del buffer[:part_size]
                    if digest is not None:
                        digest.update(data)
                    parts[part_number] = self._storage.upload_part(
                        bucket, object_name, upload_id, part_number, data)
                    part_number += 1
                    bump(part_size)
            if buffer:
                data = bytes(buffer)
                if digest is not None:
                    digest.update(data)
                parts[part_number] = self._storage.upload_part(
                    bucket, object_name, upload_id, part_number, data)
                bump(len(data))
        finally:
            response.close()
        return digest.hexdigest() if digest is not None else None

    @staticmethod
    def _resume_offset(parts: dict[int, str], part_size: int, total_parts: int,
                       size: int) -> tuple[int, int]:
        """由已上传分片推导下一分片号与字节偏移（仅连续前缀有效）。"""
        part_number = 1
        offset = 0
        while part_number in parts:
            offset += part_size if part_number < total_parts else size - offset
            part_number += 1
        return part_number, offset

    def _verify(self, fetcher: DatasetFetcher, bucket: str, object_name: str, rel: str,
                size: int) -> None:
        """校验：优先 sha256，其次大小；失败则清理对象与侧车状态。"""
        expected = _expected_hash(fetcher, rel)
        if expected:
            got = self._storage.object_sha256(bucket, object_name)
            if got != expected:
                self._storage.remove(bucket, object_name)
                raise RuntimeError(f"sha256 mismatch for {rel}: {got} != {expected}")
        elif self._storage.object_size(bucket, object_name) != size:
            self._storage.remove(bucket, object_name)
            raise RuntimeError(f"size mismatch for {rel}")

    @staticmethod
    def _resume_key(key_prefix: str, rel: str) -> str:
        """侧车状态对象名：``<prefix>_resume/<rel>.json``。"""
        return f"{key_prefix}_resume/{rel}.json"

    def _fetch_one(self, fetcher: DatasetFetcher, spec: WsPayloads.PullSpec, staging_dir: Path,
                   rel: str, size: int) -> Path:
        """下载单个文件到暂存目录并返回路径。"""
        target = staging_dir / rel
        fetcher.download_file(spec.repoId, spec.revision, rel, size, target)
        return target

    async def _write_manifest(self, bucket: str, key_prefix: str, entries: list[dict]) -> str:
        """写入 ``_manifest.json`` 并返回其 sha256。"""
        raw = json.dumps(entries, ensure_ascii=False).encode("utf-8")
        await asyncio.to_thread(self._storage.put_bytes, bucket, key_prefix + "_manifest.json", raw)
        return hashlib.sha256(raw).hexdigest()


def _expected_hash(fetcher: Any, rel: str) -> str | None:
    """源端预期 sha256（抓取器支持时）；缺失返回 None。"""
    getter = getattr(fetcher, "expected_hash", None)
    return getter(rel) if callable(getter) else None


_SAMPLE_SUFFIXES = (".jsonl", ".json", ".csv")


def _count_sample_file(path: Path) -> int:
    """统计单个数据文件的样本数：JSONL/JSON（行式）计对象行，CSV 计数据行；否则 0。"""
    suffix = path.suffix.lower()
    if suffix in (".jsonl", ".json"):
        return _count_json_objects(path)
    if suffix == ".csv":
        return max(_count_lines(path, skip_blank=False) - 1, 0)
    return 0


def _count_samples(files: list[Path]) -> int:
    """按首个数据文件估算样本数（保留兼容入口）。"""
    for path in files:
        if path.suffix.lower() in _SAMPLE_SUFFIXES:
            return _count_sample_file(path)
    return 0


def _count_json_objects(path: Path) -> int:
    """统计行式 JSON（JSONL）以 ``{`` 开头的对象行；非行式 JSON 返回 0。"""
    count = 0
    with open(path, "r", encoding="utf-8", errors="ignore") as handle:
        for line in handle:
            if line.lstrip().startswith("{"):
                count += 1
    return count


def _count_lines(path: Path, skip_blank: bool) -> int:
    """统计文本行数。"""
    count = 0
    with open(path, "r", encoding="utf-8", errors="ignore") as handle:
        for line in handle:
            if skip_blank and not line.strip():
                continue
            count += 1
    return count
