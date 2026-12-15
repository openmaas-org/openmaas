# AI-MaaS - AI Model as a Service Platform
# Copyright (c) 2026 清如许 <solomonxu@163.com>
# SPDX-License-Identifier: Apache-2.0

"""图像输出：上传 MinIO 并返回 s3:// 地址。"""

from __future__ import annotations

import hashlib
import logging
from dataclasses import dataclass

from maas_runtime.storage import MinioStorage
from imagegen_worker.settings import ImageGenSettings

logger = logging.getLogger(__name__)


class OutputError(RuntimeError):
    """输出上传失败。"""


@dataclass(frozen=True)
class OutputInfo:
    """上传结果。"""

    bucket: str
    key: str
    uri: str
    size_bytes: int
    checksum: str


class OutputWriter:
    """PNG bytes → MinIO 对象。"""

    def __init__(self, settings: ImageGenSettings) -> None:
        self._settings = settings
        self._storage = MinioStorage(settings.minio_endpoint, settings.minio_access_key,
                                     settings.minio_secret_key, settings.minio_secure)
        self._bucket_ready: set[str] = set()

    def write(self, task_id: str, prefix: str, bucket: str, data: bytes) -> OutputInfo:
        """上传最终 PNG；对象 key 为 ``<prefix>/<taskId>.png``。"""
        return self._write(task_id, build_key(prefix, task_id), bucket, data)

    def write_snapshot(self, task_id: str, prefix: str, bucket: str, step: int,
                       data: bytes) -> OutputInfo:
        """上传过程快照；对象 key 为 ``<prefix>/snapshots/step-XXXX.png``。"""
        return self._write(task_id, build_snapshot_key(prefix, task_id, step), bucket, data)

    def _write(self, task_id: str, key: str, bucket: str, data: bytes) -> OutputInfo:
        target_bucket = (bucket or self._settings.imagegen_output_bucket or "maas-app").strip()
        checksum = hashlib.sha256(data).hexdigest()
        try:
            if target_bucket not in self._bucket_ready:
                self._storage.ensure_bucket(target_bucket)
                self._bucket_ready.add(target_bucket)
            self._storage.put_bytes(target_bucket, key, data, content_type="image/png")
        except Exception as ex:  # noqa: BLE001 - 统一映射为输出失败
            raise OutputError(f"upload {target_bucket}/{key} failed: {ex}") from ex
        uri = f"s3://{target_bucket}/{key}"
        logger.info("[IMAGEGEN OUTPUT] taskId=%s uri=%s bytes=%s", task_id, uri, len(data))
        return OutputInfo(target_bucket, key, uri, len(data), checksum)


def build_key(prefix: str, task_id: str) -> str:
    """规范化最终图对象 key，拒绝路径穿越。"""
    return _build_key(prefix, f"{task_id}.png")


def build_snapshot_key(prefix: str, task_id: str, step: int) -> str:
    """规范化过程快照 key，拒绝路径穿越。"""
    return _build_key(prefix, f"snapshots/step-{max(1, int(step)):04d}.png")


def _build_key(prefix: str, suffix: str) -> str:
    clean = (prefix or "").strip().lstrip("/")
    if not clean:
        clean = "images"
    parts = [part for part in clean.split("/") if part and part != "."]
    if any(part == ".." for part in parts):
        raise ValueError("outputPrefix must not contain '..'")
    return "/".join(parts + [suffix])
