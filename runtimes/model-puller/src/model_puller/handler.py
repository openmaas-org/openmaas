# AI-MaaS - AI Model as a Service Platform
# Copyright (c) 2026 清如许 <solomonxu@163.com>
# SPDX-License-Identifier: Apache-2.0

"""TASK_ASSIGN / TASK_CANCEL 业务编排。"""

from __future__ import annotations

import asyncio
import logging
import os
import time
from typing import Any, Callable

from maas_runtime.errors import RuntimeTaskError
from maas_runtime.protocol import ErrorCode, RunningTask, WsPayloads
from maas_runtime.storage import MinioStorage
from model_puller.downloader import ParallelDownloader
from model_puller.manifest import ManifestBuilder
from maas_runtime.progress import ProgressReporter
from model_puller.platform_settings import apply_platform_settings
from model_puller.pullers.base import AuthFailed, ModelSource, RemoteFile
from model_puller.resume import ResumeManager
from model_puller.settings import PullerSettings
from model_puller.task_registry import TaskRegistry
from model_puller.uploader import MinioUploader

logger = logging.getLogger(__name__)


class PullTaskHandler:
    """拉取任务处理器：实现 SDK 的 RuntimeTaskHandler 契约。"""

    def __init__(self, connector: Any, settings: PullerSettings,
                 source_factory: Callable[[str, str | None, str | None], ModelSource],
                 uploader: MinioUploader, resume: ResumeManager,
                 manifest: ManifestBuilder) -> None:
        self._connector = connector
        self._settings = settings
        self._source_factory = source_factory
        self._uploader = uploader
        self._resume = resume
        self._manifest = manifest
        self._registry = TaskRegistry()
        self._pause: set[str] = set()
        # 重派「停旧启新」中被取代的旧执行：抑制其上报名义为用户取消的终态，
        # 否则会把刚重试为 pending 的任务误置 cancelled（重派续传的旧执行会报 cancelled）。
        self._superseded: set[str] = set()

    async def on_assign(self, ctx: Any) -> None:
        """受理任务：校验、ACK、异步执行；同 taskId 重派（暂停恢复）→ 停旧启新。"""
        spec = WsPayloads.PullSpec.model_validate(ctx.spec)
        logger.info(
            "[PULLER TASK ASSIGN] taskId=%s source=%s repoId=%s revision=%s files=%s targetUri=%s",
            ctx.task_id, spec.source, spec.repoId, spec.revision, spec.files, spec.targetUri)
        if not self._registry.add(ctx.task_id):
            # 暂停恢复：同任务重派 → 重启（等待旧执行退出后以断点续传）
            logger.info("[PULLER TASK RESTART] taskId=%s reason=reassign", ctx.task_id)
            asyncio.create_task(self._restart(ctx, spec))
            return
        if spec.source not in ("hf", "modelscope"):
            self._registry.remove(ctx.task_id)
            await self._connector.report_ack(ctx.task_id, False,
                                             f"unsupported source: {spec.source}")
            return
        await self._connector.report_ack(ctx.task_id, True)
        asyncio.create_task(self._execute(ctx, spec))

    async def _restart(self, ctx: Any, spec: Any) -> None:
        """停旧启新：等待旧执行退出（释放 registry），再以同 taskId 续传重跑。"""
        old = self._registry.get(ctx.task_id)
        if old is not None:
            self._superseded.add(ctx.task_id)
            old.cancel_event.set()
        for _ in range(600):
            if self._registry.get(ctx.task_id) is None:
                break
            await asyncio.sleep(0.1)
        self._superseded.discard(ctx.task_id)
        self._pause.discard(ctx.task_id)
        if not self._registry.add(ctx.task_id):
            self._registry.remove(ctx.task_id)
            self._registry.add(ctx.task_id)
        await self._connector.report_ack(ctx.task_id, True)
        asyncio.create_task(self._execute(ctx, spec))

    async def on_cancel(self, task_id: str, reason: str) -> None:
        """触发停止事件：暂停（保留断点，不上报终态）与取消（上报 cancelled）语义不同。"""
        entry = self._registry.get(task_id)
        if entry is not None:
            if reason and "paus" in reason.lower():
                self._pause.add(task_id)
                logger.info("[PULLER TASK PAUSE] taskId=%s reason=%s", task_id, reason)
            else:
                logger.info("[PULLER TASK CANCEL] taskId=%s reason=%s", task_id, reason)
            entry.cancel_event.set()

    def running_tasks(self) -> list[RunningTask]:
        """上报在途任务快照，供 NODE_REGISTER 重连对账。"""
        return [RunningTask(taskId=task_id, status="running", progress=entry.progress)
                for task_id, entry in self._registry.items()]

    async def _execute(self, ctx: Any, spec: WsPayloads.PullSpec) -> None:
        """执行并统一上报终态。"""
        try:
            await asyncio.wait_for(self._run_pipeline(ctx, spec), ctx.timeout_seconds)
        except asyncio.CancelledError:
            if ctx.task_id in self._pause:
                # 暂停：保留断点，不上报终态（后端已置 PAUSED；恢复时凭同 taskId 重派续传）
                logger.info("[PULLER TASK PAUSED] taskId=%s (no terminal result)", ctx.task_id)
            elif ctx.task_id in self._superseded:
                # 重派停旧启新：旧执行不应上报终态，避免误置刚重试的任务为 cancelled
                logger.info("[PULLER TASK SUPERSEDED] taskId=%s (no terminal result)", ctx.task_id)
            else:
                logger.info("[PULLER REPORT RESULT] taskId=%s status=cancelled", ctx.task_id)
                await self._connector.report_result(ctx.task_id, "cancelled")
        except RuntimeTaskError as exc:
            logger.error("[PULLER REPORT ERROR] taskId=%s errorCode=%s errorMessage=%s",
                         ctx.task_id, exc.code, exc.message)
            await self._connector.report_error(ctx.task_id, exc.code, exc.message, exc.detail)
        except AuthFailed as exc:
            # 401/403 已由源适配器分类；保留可操作提示（Token/license/gated endpoint）
            logger.error("[PULLER REPORT AUTH ERROR] taskId=%s errorMessage=%s",
                         ctx.task_id, exc)
            await self._connector.report_error(
                ctx.task_id, ErrorCode.MODEL_DOWNLOAD_FAILED, str(exc))
        except Exception as exc:  # noqa: BLE001 - 兜底为可重试下载失败
            logger.exception("[PULLER REPORT ERROR] taskId=%s errorCode=%s errorMessage=%s",
                             ctx.task_id, ErrorCode.MODEL_DOWNLOAD_FAILED, str(exc))
            await self._connector.report_error(
                ctx.task_id, ErrorCode.MODEL_DOWNLOAD_FAILED, str(exc) or type(exc).__name__)
        finally:
            self._registry.remove(ctx.task_id)
            self._pause.discard(ctx.task_id)
            self._superseded.discard(ctx.task_id)

    async def _run_pipeline(self, ctx: Any, spec: WsPayloads.PullSpec) -> None:
        """下载全流程：列文件 → 并行下载上传 → 写清单 → 上报成功。"""
        started = time.monotonic()
        # 设置页可能在 puller 启动后保存 Token；任务开始时刷新一次，显式环境变量仍优先
        await asyncio.to_thread(apply_platform_settings, self._settings)
        source = self._source_factory(spec.source,
                                      self._resolve_secret(spec.secretRef, spec.source),
                                      spec.endpoint)
        revision = await source.resolve_revision(spec.repoId, spec.revision)
        files = await source.list_files(spec.repoId, spec.revision, spec.files,
                                        spec.excludePatterns)
        total_bytes = sum(f.size for f in files)
        logger.info("[PULLER FILES LISTED] taskId=%s repoId=%s revision=%s fileCount=%s totalBytes=%s",
                    ctx.task_id, spec.repoId, revision, len(files), total_bytes)
        if self._settings.dry_run:
            logger.info("[PULLER DRY-RUN] taskId=%s source=%s repoId=%s files=%s 跳过下载",
                        ctx.task_id, spec.source, spec.repoId, len(files))
            await self._connector.report_result(ctx.task_id, "succeeded",
                                                output_uri=spec.targetUri, size_bytes=0,
                                                dry_run=True)
            return
        _, object_prefix = MinioStorage.parse_uri(spec.targetUri)
        # 恢复首帧即真实：预扫描「已上传对象」与「本地 .part 续传偏移」作为初始已下载。
        seed_bytes, seed_files = await asyncio.to_thread(
            self._scan_resume, spec, files, object_prefix)
        progress = ProgressReporter(self._connector, ctx.task_id, total_bytes, len(files),
                                    self._settings.progress_throttle_s,
                                    initial_bytes=seed_bytes, initial_files=seed_files)
        entry = self._registry.get(ctx.task_id)
        await progress.set_phase("downloading")
        downloader = ParallelDownloader(source, self._uploader, self._resume, progress,
                                        self._settings.max_parallel_files, entry.cancel_event,
                                        stream_upload=self._settings.puller_stream_upload,
                                        stream_part_size=self._settings.puller_stream_part_mib * 1024 * 1024)
        entries = await downloader.run(spec.repoId, revision, spec.targetUri, object_prefix, files)
        await progress.finalize()  # 已拉取量对齐总量（含已存在文件）
        await progress.set_phase("manifest")
        raw, checksum, total = self._manifest.build(
            spec.repoId, spec.revision or "main", revision, self._settings.hf_endpoint, entries)
        self._uploader.put_bytes(object_prefix + "_manifest.json", raw)
        logger.info("[PULLER TASK COMPLETE] taskId=%s totalFiles=%s totalBytes=%s totalDuration=%.1fs",
                    ctx.task_id, len(files), total, time.monotonic() - started)
        await self._connector.report_result(ctx.task_id, "succeeded", output_uri=spec.targetUri,
                                            checksum=checksum, size_bytes=total)
        logger.info("[PULLER REPORT RESULT] taskId=%s status=succeeded checksum=%s sizeBytes=%s",
                    ctx.task_id, checksum, total)

    def _scan_resume(self, spec: WsPayloads.PullSpec, files: list[RemoteFile],
                     object_prefix: str) -> tuple[int, int]:
        """预扫描恢复量：已上传完整对象计满 + 本地 .part 续传偏移（陈旧偏移丢弃）。

        返回 (seed_bytes, seed_files)；供 ProgressReporter 作为初始已下载，避免恢复首帧显示 0。
        """
        seed_bytes = 0
        seed_files = 0
        for remote in files:
            key = object_prefix + remote.path
            if self._uploader.exists_with_size(key, remote.size):
                seed_bytes += remote.size
                seed_files += 1
                continue
            part = self._resume.part_path(spec.targetUri, remote.path)
            offset = self._resume.offset(part)
            if remote.size and offset > remote.size:
                offset = 0  # 陈旧 .part：与下载器一致，丢弃重下
            seed_bytes += offset
        return seed_bytes, seed_files

    def _resolve_secret(self, secret_ref: str | None, source: str | None) -> str | None:
        """按 secretRef 从环境变量解析 token；缺省按来源回落平台 Token。"""
        if secret_ref:
            env_name = "MAAS_SECRET_" + secret_ref.upper().replace("-", "_")
            value = os.environ.get(env_name)
            if value:
                return value
        if (source or "hf").lower() == "modelscope":
            return self._settings.ms_token or None
        return self._settings.hf_token or None
