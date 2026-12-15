# AI-MaaS - AI Model as a Service Platform
# Copyright (c) 2026 清如许 <solomonxu@163.com>
# SPDX-License-Identifier: Apache-2.0

"""MinIO/S3 存储封装：上传 / 下载 / 校验和。"""

from __future__ import annotations

import hashlib
from collections import namedtuple
from pathlib import Path
from typing import Any, Iterator

#: multipart 完成分片（与 minio.datatypes.Part 字段一致；仅需 part_number/etag 属性）
_Part = namedtuple("_Part", ["part_number", "etag"])


def sha256_of_file(path: str | Path) -> str:
    digest = hashlib.sha256()
    with open(path, "rb") as handle:
        for chunk in iter(lambda: handle.read(1024 * 1024), b""):
            digest.update(chunk)
    return digest.hexdigest()


#: 视为“multipart uploadId 失效（过期/被中止）”的错误码。
_NO_SUCH_UPLOAD_CODES = ("NoSuchUpload", "InvalidUploadId", "NoSuchKey")


def _is_no_such_upload(ex: BaseException) -> bool:
    """判断异常是否为“分片上传不存在”（需重新 initiate 自愈）。"""
    code = getattr(ex, "code", None)
    if code in _NO_SUCH_UPLOAD_CODES:
        return True
    try:
        from minio.error import S3Error  # 延迟导入
    except Exception:  # noqa: BLE001
        return False
    return isinstance(ex, S3Error) and str(getattr(ex, "code", "")) in _NO_SUCH_UPLOAD_CODES



class MinioStorage:
    """薄封装，延迟导入 minio 依赖。"""

    def __init__(self, endpoint: str, access_key: str, secret_key: str, secure: bool = False) -> None:
        from minio import Minio  # 延迟导入

        self._client = Minio(endpoint, access_key=access_key, secret_key=secret_key, secure=secure)

    def ensure_bucket(self, bucket: str) -> None:
        if not self._client.bucket_exists(bucket):
            self._client.make_bucket(bucket)

    def upload(self, bucket: str, object_name: str, file_path: str | Path) -> str:
        self._client.fput_object(bucket, object_name, str(file_path))
        return f"s3://{bucket}/{object_name}"

    def upload_resumable(self, bucket: str, object_name: str, file_path: str | Path,
                         state_path: str | Path, part_size: int | None = None) -> str:
        """可恢复上传（MinIO 分段）：大文件用 multipart，中断后仅补未完成分片。

        ``state_path`` 持久化 ``uploadId`` 与已完成分片（etag）；完成后清理。
        小于片段阈值时回退普通上传。失败时保留状态文件与本地文件以便下次续传。

        **自愈**：uploadId 过期/被中止（``NoSuchUpload``）时，先尝试“收养”该对象
        仍存在的其它未完成上传以复用分片，否则重新 initiate；运行中分片上传遇到该错误
        亦重试一次（重新 initiate 后仅补缺失分片）。
        """
        import json
        import os

        path = Path(file_path)
        size = os.path.getsize(path)
        if part_size is None:
            part_size = int(os.environ.get("MAAS_UPLOAD_PART_MIB", "64")) * 1024 * 1024
        # S3/MinIO 分段最小 5MiB（末段除外），过小会被拒（EntityTooSmall）
        part_size = max(part_size, 5 * 1024 * 1024)
        if size < part_size:
            return self.upload(bucket, object_name, path)

        state_file = Path(state_path)
        state: dict = {}
        if state_file.is_file():
            try:
                state = json.loads(state_file.read_text(encoding="utf-8"))
            except Exception:  # noqa: BLE001
                state = {}
        upload_id = state.get("uploadId")
        parts = {int(k): v for k, v in (state.get("parts") or {}).items()}

        for attempt in (1, 2):
            upload_id, parts = self._ensure_upload(bucket, object_name, upload_id, parts,
                                                   force_new=(attempt > 1))
            state = {"uploadId": upload_id, "parts": {str(k): v for k, v in parts.items()}, "size": size}
            state_file.parent.mkdir(parents=True, exist_ok=True)
            try:
                with open(path, "rb") as fh:
                    part_number = 1
                    offset = 0
                    while offset < size:
                        length = min(part_size, size - offset)
                        if part_number not in parts:
                            fh.seek(offset)
                            data = fh.read(length)
                            etag = self._client._upload_part(  # noqa: SLF001
                                bucket, object_name, data, {}, upload_id, part_number)
                            parts[part_number] = etag
                            state["parts"] = {str(k): v for k, v in parts.items()}
                            state_file.write_text(json.dumps(state), encoding="utf-8")
                        offset += length
                        part_number += 1
                part_list = [_Part(pn, etag) for pn, etag in sorted(parts.items())]
                self._client._complete_multipart_upload(bucket, object_name, upload_id, part_list)  # noqa: SLF001
                state_file.unlink(missing_ok=True)
                return f"s3://{bucket}/{object_name}"
            except Exception as ex:  # noqa: BLE001
                if attempt == 1 and _is_no_such_upload(ex):
                    self.abort_multipart(bucket, object_name, upload_id)  # best-effort
                    upload_id = None
                    parts = {}
                    state_file.unlink(missing_ok=True)
                    continue
                raise
        raise RuntimeError("unreachable")  # pragma: no cover

    def _ensure_upload(self, bucket: str, object_name: str, upload_id: str | None,
                       parts: dict[int, str], force_new: bool = False) -> tuple[str, dict[int, str]]:
        """返回可用的 (uploadId, 已完成分片)；uploadId 失效则收养现存上传或新建。"""
        if not force_new and upload_id:
            try:
                return upload_id, dict(self.list_parts(bucket, object_name, upload_id))
            except Exception as ex:  # noqa: BLE001
                if not _is_no_such_upload(ex):
                    return upload_id, parts          # 非过期错误：以本地 parts 尽力续传
        if not force_new:
            adopted = self._adopt_upload(bucket, object_name)
            if adopted:
                try:
                    return adopted, dict(self.list_parts(bucket, object_name, adopted))
                except Exception:  # noqa: BLE001 - 收养失败则回退新建
                    pass
        return self._client._create_multipart_upload(bucket, object_name, {}), {}  # noqa: SLF001

    def ensure_multipart(self, bucket: str, object_name: str, state_path: str | Path,
                         size: int) -> tuple[str, dict[int, str], Path]:
        """加载/校验 multipart 状态（供流式直传）：失效则收养或新建。

        :return: (upload_id, 已完成分片, 状态文件路径)
        """
        import json

        state_file = Path(state_path)
        state: dict = {}
        if state_file.is_file():
            try:
                state = json.loads(state_file.read_text(encoding="utf-8"))
            except Exception:  # noqa: BLE001
                state = {}
        parts = {int(k): v for k, v in (state.get("parts") or {}).items()}
        upload_id, parts = self._ensure_upload(bucket, object_name, state.get("uploadId"), parts)
        self.save_multipart_state(state_file, upload_id, parts, size)
        return upload_id, parts, state_file

    def save_multipart_state(self, state_file: str | Path, upload_id: str,
                             parts: dict[int, str], size: int) -> None:
        """持久化 multipart 状态（uploadId + 已完成分片）。"""
        import json

        path = Path(state_file)
        path.parent.mkdir(parents=True, exist_ok=True)
        path.write_text(json.dumps(
            {"uploadId": upload_id, "parts": {str(k): v for k, v in parts.items()}, "size": size}),
            encoding="utf-8")

    def next_missing_part(self, parts: dict[int, str]) -> int:
        """从 1 起第一个缺失的分片号（分片连续；用于续传起点）。"""
        n = 1
        while n in parts:
            n += 1
        return n

    def adopt_upload(self, bucket: str, object_name: str) -> str | None:
        """公开：收养该对象仍存在的未完成分片上传，返回 uploadId（无则 None）。"""
        return self._adopt_upload(bucket, object_name)

    def _adopt_upload(self, bucket: str, object_name: str) -> str | None:
        """列出该对象仍存在的未完成分片上传，返回其 uploadId（收养以复用分片）。"""
        try:
            listed = self._client._list_multipart_uploads(bucket, prefix=object_name)  # noqa: SLF001
        except Exception:  # noqa: BLE001 - 不支持/失败则视为无可收养
            return None
        for up in (getattr(listed, "uploads", None) or []):
            if getattr(up, "object_name", None) == object_name:
                return getattr(up, "upload_id", None)
        return None

    def put_bytes(self, bucket: str, object_name: str, data: bytes,
                  content_type: str = "application/json") -> str:
        """写入内存字节对象（如 ``_manifest.json``），返回 s3:// 地址。

        使用 ``put_object`` 而非 ``fput_object``，避免为小文件落盘临时文件。
        """
        from io import BytesIO  # 延迟导入，保持模块顶层无重依赖

        self._client.put_object(bucket, object_name, BytesIO(data),
                                length=len(data), content_type=content_type)
        return f"s3://{bucket}/{object_name}"

    def get_json(self, bucket: str, object_name: str) -> dict | None:
        """读取 JSON 对象；不存在或非法返回 ``None``。"""
        import json

        try:
            resp = self._client.get_object(bucket, object_name)
            try:
                return json.loads(resp.read())
            finally:
                resp.close()
                resp.release_conn()
        except Exception:  # noqa: BLE001 - 不存在视为无状态
            return None

    # ---- 分片上传原语（供流式直传/断点续传使用） ----

    def initiate_multipart(self, bucket: str, object_name: str) -> str:
        """开启分片上传，返回 ``uploadId``。"""
        return self._client._create_multipart_upload(bucket, object_name, {})  # noqa: SLF001

    def list_parts(self, bucket: str, object_name: str, upload_id: str) -> dict[int, str]:
        """列出已上传分片 ``{part_number: etag}``。"""
        parts: dict[int, str] = {}
        listed = self._client._list_parts(bucket, object_name, upload_id)  # noqa: SLF001
        for part in (getattr(listed, "parts", None) or []):
            parts[int(part.part_number)] = part.etag
        return parts

    def upload_part(self, bucket: str, object_name: str, upload_id: str,
                    part_number: int, data: bytes) -> str:
        """上传单个分片，返回其 etag。"""
        return self._client._upload_part(  # noqa: SLF001
            bucket, object_name, data, {}, upload_id, part_number)

    def complete_multipart(self, bucket: str, object_name: str, upload_id: str,
                           parts: dict[int, str]) -> str:
        """完成分片上传，返回对象 etag。"""
        part_list = [_Part(pn, etag) for pn, etag in sorted(parts.items())]
        return self._client._complete_multipart_upload(  # noqa: SLF001
            bucket, object_name, upload_id, part_list)

    def abort_multipart(self, bucket: str, object_name: str, upload_id: str) -> None:
        """中止分片上传（清理未完成分片）。"""
        try:
            self._client._abort_multipart_upload(bucket, object_name, upload_id)  # noqa: SLF001
        except Exception:  # noqa: BLE001 - 中止失败不阻断
            pass

    def iter_lines(self, bucket: str, object_name: str, encoding: str = "utf-8",
                   chunk_size: int = 1 << 20, max_buf_bytes: int = 64 << 20) -> "Iterator[str]":
        """流式按行读取对象（分块），用于大文件采样，避免整文件入内存。

        **内存上限**：缓冲区超过 ``max_buf_bytes``（默认 64MiB）仍无换行时，按块产出一行，
        防止“单行超长文件（如整文件一行 JSON 数组）”把内存打满。
        """
        resp = self._client.get_object(bucket, object_name)
        buf = bytearray()
        try:
            for chunk in resp.stream(chunk_size):
                if not chunk:
                    continue
                buf += chunk
                while True:
                    idx = buf.find(b"\n")
                    if idx < 0:
                        break
                    yield bytes(buf[:idx]).decode(encoding, errors="ignore").rstrip("\r")
                    del buf[: idx + 1]
                if len(buf) > max_buf_bytes:   # 无换行超长：按块产出，避免 OOM
                    yield bytes(buf).decode(encoding, errors="ignore").rstrip("\r")
                    buf = bytearray()
            if buf:
                yield bytes(buf).decode(encoding, errors="ignore").rstrip("\r")
        finally:
            resp.close()
            resp.release_conn()

    def object_sha256(self, bucket: str, object_name: str) -> str:
        """流式读取对象并计算 sha256（用于落库校验）。"""
        digest = hashlib.sha256()
        resp = self._client.get_object(bucket, object_name)
        try:
            for chunk in resp.stream(1024 * 1024):
                digest.update(chunk)
        finally:
            resp.close()
            resp.release_conn()
        return digest.hexdigest()

    def object_size(self, bucket: str, object_name: str) -> int:
        """返回对象字节大小。"""
        return int(self._client.stat_object(bucket, object_name).size)

    def download(self, bucket: str, object_name: str, dest: str | Path) -> None:
        self._client.fget_object(bucket, object_name, str(dest))

    def get_bytes(self, bucket: str, object_name: str, offset: int = 0,
                  length: int | None = None) -> bytes:
        """读取对象字节（可指定范围），用于读取文件头/小 JSON 而无需下载整个对象。"""
        kwargs: dict = {"offset": offset}
        if length is not None:
            kwargs["length"] = length
        resp = self._client.get_object(bucket, object_name, **kwargs)
        try:
            return resp.read()
        finally:
            resp.close()
            resp.release_conn()

    @staticmethod
    def parse_uri(uri: str) -> tuple[str, str]:
        if not uri.startswith("s3://"):
            raise ValueError(f"unsupported uri: {uri}")
        rest = uri[len("s3://"):]
        bucket, _, key = rest.partition("/")
        return bucket, key

    def stat(self, bucket: str, object_name: str) -> Any:
        return self._client.stat_object(bucket, object_name)

    def list_objects(self, bucket: str, prefix: str) -> list[str]:
        """列出前缀下所有对象名（递归）。"""
        return [obj.object_name for obj in self._client.list_objects(bucket, prefix=prefix, recursive=True)]

    def remove(self, bucket: str, object_name: str) -> None:
        """删除单个对象（不存在视为成功）。"""
        try:
            self._client.remove_object(bucket, object_name)
        except Exception:  # noqa: BLE001 - 删除失败不阻断
            pass

    def download_prefix(self, bucket: str, prefix: str, dest_dir: str | Path) -> list[str]:
        """下载前缀下所有对象到本地目录，返回相对文件名列表。"""
        base = Path(dest_dir)
        base.mkdir(parents=True, exist_ok=True)
        names: list[str] = []
        for object_name in self.list_objects(bucket, prefix):
            if object_name.endswith("/"):
                continue
            rel = object_name[len(prefix):].lstrip("/") or Path(object_name).name
            target = base / rel
            target.parent.mkdir(parents=True, exist_ok=True)
            self.download(bucket, object_name, target)
            names.append(rel)
        return names
