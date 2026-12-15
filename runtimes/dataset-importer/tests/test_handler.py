# AI-MaaS - AI Model as a Service Platform
# Copyright (c) 2026 清如许 <solomonxu@163.com>
# SPDX-License-Identifier: Apache-2.0

"""ImportTaskHandler 单测：进度上报、样本统计与清单写入（无网络）。"""

from __future__ import annotations

import asyncio
import tempfile
from pathlib import Path

from maas_runtime.connector import TaskContext
from maas_runtime.protocol import RuntimeType
from dataset_importer.handler import ImportTaskHandler
from dataset_importer.settings import ImporterSettings


class _FakeConnector:
    """记录上行消息的假连接器。"""

    def __init__(self) -> None:
        self.acks: list[tuple] = []
        self.progress: list[int] = []
        self.results: list[dict] = []
        self.errors: list[tuple] = []

    async def report_ack(self, task_id, accepted, reason=None):
        self.acks.append((task_id, accepted))

    async def report_progress(self, task_id, phase, progress, **kw):
        self.progress.append(progress)

    async def report_result(self, task_id, status, **kw):
        self.results.append({"status": status, **kw})

    async def report_error(self, task_id, code, message, detail=None):
        self.errors.append((code, message))


class _FakeStorage:
    """内存对象存储，模拟 MinioStorage 的上传接口。"""

    def __init__(self) -> None:
        self.objects: dict[str, bytes] = {}

    def ensure_bucket(self, bucket: str) -> None:
        pass

    def upload(self, bucket: str, object_name: str, file_path) -> str:
        self.objects[f"{bucket}/{object_name}"] = Path(file_path).read_bytes()
        return f"s3://{bucket}/{object_name}"

    def put_bytes(self, bucket: str, object_name: str, data: bytes,
                  content_type="application/json") -> str:
        self.objects[f"{bucket}/{object_name}"] = data
        return f"s3://{bucket}/{object_name}"


class _FakeFetcher:
    """提供清单 + 按需生成文件内容（JSONL 与 TXT）。"""

    _CONTENT = {
        "data.jsonl": '{"a": 1}\n{"a": 2}\n{"a": 3}\n',
        "notes.txt": "hello world\n",
    }

    def list_files(self, repo_id: str, revision: str | None,
                   patterns: list[str] | None) -> list[tuple[str, int]]:
        return [(name, len(body.encode("utf-8"))) for name, body in self._CONTENT.items()]

    def download_file(self, repo_id: str, revision: str | None, rel_path: str, size: int,
                      target: Path) -> None:
        target.parent.mkdir(parents=True, exist_ok=True)
        target.write_text(self._CONTENT[rel_path], encoding="utf-8")

    def snapshot(self, repo_id: str, revision: str | None, patterns: list[str] | None,
                 dest: str) -> list[Path]:
        base = Path(dest)
        base.mkdir(parents=True, exist_ok=True)
        out: list[Path] = []
        for name, body in self._CONTENT.items():
            path = base / name
            path.write_text(body, encoding="utf-8")
            out.append(path)
        return sorted(out)


def _ctx(task_id: str) -> TaskContext:
    """构造 hf 数据集导入任务上下文。"""
    spec = {
        "source": "hf",
        "repoId": "owner/dataset",
        "revision": "main",
        "files": ["*.jsonl", "*.txt"],
        "targetUri": "s3://maas-datasets/tenant-0/42/",
    }
    return TaskContext(task_id=task_id, component=RuntimeType.DATASET_IMPORTER, spec=spec,
                       timeout_seconds=60)


def test_import_reports_progress_and_manifest() -> None:
    """ACCEPT → 上传两文件 → 写清单 → 成功结果，样本数来自 JSONL。"""

    async def scenario() -> None:
        with tempfile.TemporaryDirectory() as tmp:
            connector = _FakeConnector()
            storage = _FakeStorage()
            settings = ImporterSettings(staging_dir=Path(tmp), progress_throttle_s=0.0,
                                        _env_file=None)
            handler = ImportTaskHandler(connector, settings, storage, _FakeFetcher())

            await handler.on_assign(_ctx("2001"))
            await asyncio.sleep(0.05)  # 等待后台执行完成

            assert connector.acks == [("2001", True)]
            assert connector.progress and connector.progress[-1] == 100
            assert not connector.errors
            result = connector.results[0]
            assert result["status"] == "succeeded"
            assert result["output_uri"] == "s3://maas-datasets/tenant-0/42/"
            assert result["metrics"]["fileCount"] == 2
            assert result["metrics"]["sampleCount"] == 3
            assert any(key.endswith("_manifest.json") for key in storage.objects)

    asyncio.run(scenario())


def test_count_samples_json_lines(tmp_path: Path) -> None:
    """行式 JSON（.json，JSONL）按对象行计数；CSV 计数据行。"""
    from dataset_importer.handler import _count_samples

    jsonl = tmp_path / "data.json"
    jsonl.write_text('{"a":1}\n\n{"a":2}\n{"a":3}\n', encoding="utf-8")
    assert _count_samples([jsonl]) == 3

    csv = tmp_path / "data.csv"
    csv.write_text("a,b\n1,2\n3,4\n", encoding="utf-8")
    assert _count_samples([csv]) == 2


def test_pipeline_uploads_and_cleans_staging() -> None:
    """流水线：边下边传，结束后暂存目录清空、MinIO 有对象、清单存在。"""

    async def scenario() -> None:
        with tempfile.TemporaryDirectory() as tmp:
            connector = _FakeConnector()
            storage = _FakeStorage()
            settings = ImporterSettings(staging_dir=Path(tmp), progress_throttle_s=0.0,
                                        download_concurrency=2, _env_file=None)
            handler = ImportTaskHandler(connector, settings, storage, _FakeFetcher())

            await handler.on_assign(_ctx("2002"))
            await asyncio.sleep(0.05)

            assert connector.results[0]["status"] == "succeeded"
            assert len([k for k in storage.objects if k.endswith(".jsonl")]) == 1
            assert len([k for k in storage.objects if k.endswith(".txt")]) == 1
            assert not list(Path(tmp).rglob("*.jsonl"))
            assert not list(Path(tmp).rglob("*.txt"))

    asyncio.run(scenario())


class _GatedFetcher:
    """fast.* 立即可下；slow.bin 阻塞直到 release 事件置位。"""

    def __init__(self, release) -> None:
        self._release = release

    def list_files(self, repo_id, revision, patterns):
        return [("fast1.txt", 1), ("fast2.txt", 1), ("slow.bin", 1)]

    def download_file(self, repo_id, revision, rel_path, size, target):
        if rel_path == "slow.bin":
            self._release.wait(timeout=5)
        target.parent.mkdir(parents=True, exist_ok=True)
        target.write_text("x", encoding="utf-8")


def test_pipeline_sliding_window_no_batch_barrier() -> None:
    """慢文件不应阻塞快文件上传（滑动窗口，而非固定批量等待）。"""
    import threading

    async def scenario() -> None:
        with tempfile.TemporaryDirectory() as tmp:
            release = threading.Event()
            connector = _FakeConnector()
            storage = _FakeStorage()
            settings = ImporterSettings(staging_dir=Path(tmp), progress_throttle_s=0.0,
                                        download_concurrency=3, _env_file=None)
            handler = ImportTaskHandler(connector, settings, storage, _GatedFetcher(release))

            await handler.on_assign(_ctx("2003"))
            for _ in range(50):
                await asyncio.sleep(0.02)
                if any(k.endswith("fast1.txt") for k in storage.objects):
                    break
            assert any(k.endswith("fast1.txt") for k in storage.objects)
            assert not any(k.endswith("slow.bin") for k in storage.objects)
            release.set()
            await asyncio.sleep(0.1)
            assert any(k.endswith("slow.bin") for k in storage.objects)

    asyncio.run(scenario())


def test_pause_vs_cancel_distinguished() -> None:
    """暂停（paused by user）标记暂停且不上报终态；取消（cancelled by user）上报 cancelled。"""
    async def scenario() -> None:
        with tempfile.TemporaryDirectory() as tmp:
            connector = _FakeConnector()
            storage = _FakeStorage()
            settings = ImporterSettings(staging_dir=Path(tmp), progress_throttle_s=0.0,
                                        _env_file=None)
            handler = ImportTaskHandler(connector, settings, storage, _FakeFetcher())
            ev = asyncio.Event()
            handler._running["p1"] = ev
            await handler.on_cancel("p1", "paused by user")
            assert "p1" in handler._pause and ev.is_set()
            # 暂停不上报终态
            assert connector.results == []
            # 取消语义
            ev2 = asyncio.Event()
            handler._running["c1"] = ev2
            await handler.on_cancel("c1", "cancelled by user")
            assert "c1" not in handler._pause and ev2.is_set()

    asyncio.run(scenario())
