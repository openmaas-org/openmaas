# AI-MaaS - AI Model as a Service Platform
# Copyright (c) 2026 清如许 <solomonxu@163.com>
# SPDX-License-Identifier: Apache-2.0

"""MinIO 上传封装：存在性检测 + 上传（含流式直传原语）。"""

from __future__ import annotations

from pathlib import Path

from maas_runtime.storage import MinioStorage


class MinioUploader:
    """基于 SDK MinioStorage 的上传器。"""

    def __init__(self, storage: MinioStorage, bucket: str) -> None:
        self._storage = storage
        self._bucket = bucket

    def ensure_bucket(self) -> None:
        """确保桶存在。"""
        self._storage.ensure_bucket(self._bucket)

    def exists_with_size(self, object_key: str, size: int) -> bool:
        """对象已存在且大小一致 → 视为上传完成（文件级续传）。"""
        try:
            return int(self._storage.stat(self._bucket, object_key).size) == size
        except Exception:  # noqa: BLE001 - 对象不存在或临时故障
            return False

    def upload_file(self, object_key: str, local: Path, state_path: Path | None = None) -> str:
        """上传本地文件（大文件走可恢复分段上传），返回 s3:// 地址。"""
        if state_path is not None:
            return self._storage.upload_resumable(self._bucket, object_key, local, state_path)
        return self._storage.upload(self._bucket, object_key, local)

    # ---- 流式直传原语（不落本地盘：源流 → 分片直传 MinIO） ----

    def ensure_multipart(self, object_key: str, state_path: Path, size: int) -> tuple[str, dict, Path]:
        """加载/校验 multipart 状态（失效则收养或新建）。"""
        return self._storage.ensure_multipart(self._bucket, object_key, state_path, size)

    def upload_part(self, object_key: str, upload_id: str, part_number: int, data: bytes) -> str:
        """上传单个分片，返回 etag。"""
        return self._storage.upload_part(self._bucket, object_key, upload_id, part_number, data)

    def complete_multipart(self, object_key: str, upload_id: str, parts: dict[int, str]) -> str:
        """完成分片上传。"""
        return self._storage.complete_multipart(self._bucket, object_key, upload_id, parts)

    def abort_multipart(self, object_key: str, upload_id: str) -> None:
        """中止分片上传（尽力而为）。"""
        self._storage.abort_multipart(self._bucket, object_key, upload_id)

    def save_state(self, state_file: Path, upload_id: str, parts: dict[int, str], size: int) -> None:
        """持久化 multipart 状态。"""
        self._storage.save_multipart_state(state_file, upload_id, parts, size)

    def object_uri(self, object_key: str) -> str:
        """对象 s3:// 地址。"""
        return f"s3://{self._bucket}/{object_key}"

    def put_bytes(self, object_key: str, data: bytes) -> None:
        """写入内存字节（如 _manifest.json）。"""
        self._storage.put_bytes(self._bucket, object_key, data)
