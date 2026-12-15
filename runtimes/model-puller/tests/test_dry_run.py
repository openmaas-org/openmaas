# AI-MaaS - AI Model as a Service Platform
# Copyright (c) 2026 清如许 <solomonxu@163.com>
# SPDX-License-Identifier: Apache-2.0

"""Puller dry-run 单测：仅校验来源/仓库，不下载、不上传，直接上报成功。"""

from __future__ import annotations

import asyncio

from maas_runtime.connector import TaskContext
from maas_runtime.protocol import RuntimeType
from model_puller.handler import PullTaskHandler
from model_puller.pullers.base import RemoteFile
from model_puller.settings import PullerSettings


class _FakeConnector:
    def __init__(self) -> None:
        self.acks: list[tuple] = []
        self.results: list[dict] = []
        self.errors: list[tuple] = []

    async def report_ack(self, task_id, accepted, reason=None):
        self.acks.append((task_id, accepted))

    async def report_progress(self, task_id, phase, progress, **kw):
        pass

    async def report_result(self, task_id, status, **kw):
        self.results.append({"status": status, **kw})

    async def report_error(self, task_id, code, message, detail=None):
        self.errors.append((code, message))


class _FakeSource:
    def __init__(self) -> None:
        self.download_called = False

    async def resolve_revision(self, repo_id, revision):
        return revision or "master"

    async def list_files(self, repo_id, revision, patterns=None, exclude_patterns=None):
        return [RemoteFile(path="config.json", size=100, sha256="a")]

    async def download_file(self, *args, **kwargs):  # pragma: no cover - 不应被调用
        self.download_called = True
        return 0


def _ctx(task_id: str, source: str = "modelscope") -> TaskContext:
    return TaskContext(task_id=task_id, component=RuntimeType.MODEL_PULLER,
                       spec={"source": source, "repoId": "Qwen/Qwen2.5-0.5B",
                             "targetUri": "s3://maas-models/base-models/tenant-0/1/master/"},
                       timeout_seconds=30)


def test_dry_run_skips_download() -> None:
    async def scenario() -> None:
        connector = _FakeConnector()
        source = _FakeSource()
        settings = PullerSettings(dry_run=True, _env_file=None)
        handler = PullTaskHandler(connector, settings,
                                  source_factory=lambda s, t, e: source,
                                  uploader=None, resume=None, manifest=None)
        await handler.on_assign(_ctx("t-dry"))
        await asyncio.sleep(0.05)
        assert connector.acks == [("t-dry", True)]
        assert connector.errors == []
        assert connector.results and connector.results[0]["status"] == "succeeded"
        assert connector.results[0]["dry_run"] is True
        assert source.download_called is False

    asyncio.run(scenario())
