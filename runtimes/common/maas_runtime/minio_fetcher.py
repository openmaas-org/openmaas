# AI-MaaS - AI Model as a Service Platform
# Copyright (c) 2026 清如许 <solomonxu@163.com>
# SPDX-License-Identifier: Apache-2.0

"""从 MinIO 下载模型/适配器前缀到本地目录（惰性导入 minio）。"""

from __future__ import annotations

from pathlib import Path


class MinioFetcher:
    """按 s3://bucket/prefix 下载对象到本地目录。"""

    def __init__(self, endpoint: str, access_key: str, secret_key: str,
                 secure: bool = False) -> None:
        self._endpoint = endpoint
        self._access_key = access_key
        self._secret_key = secret_key
        self._secure = secure

    def download(self, model_uri: str, dest_dir: str | Path) -> Path:
        """下载 model_uri 前缀下全部对象到 dest_dir，返回本地目录。

        :raises ValueError: uri 非 s3:// 或对象为空
        """
        from minio import Minio  # noqa: PLC0415 - 惰性导入

        bucket, prefix = parse_uri(model_uri)
        client = Minio(self._endpoint, access_key=self._access_key,
                       secret_key=self._secret_key, secure=self._secure)
        dest = Path(dest_dir)
        dest.mkdir(parents=True, exist_ok=True)
        # 变体入口是精确对象（如 sd_xl_base_1.0.safetensors）时直接下载单文件
        if prefix and not prefix.endswith("/"):
            name = prefix.rsplit("/", 1)[-1]
            if "." in name:
                target = dest / name
                client.fget_object(bucket, prefix, str(target))
                return dest
        downloaded = 0
        for obj in client.list_objects(bucket, prefix=prefix, recursive=True):
            name = obj.object_name[len(prefix):] if obj.object_name.startswith(prefix) \
                else obj.object_name
            local = dest / name
            local.parent.mkdir(parents=True, exist_ok=True)
            client.fget_object(bucket, obj.object_name, str(local))
            downloaded += 1
        if downloaded == 0:
            raise ValueError(f"empty model prefix: {model_uri}")
        return dest

    def download_files(self, model_uri: str, names: list[str], dest_dir: str | Path) -> Path:
        """按相对路径下载少量文件（用于单文件模型的 diffusers 配置）。"""
        from minio import Minio  # noqa: PLC0415

        bucket, prefix = parse_uri(model_uri)
        root = prefix.rstrip("/") + "/" if prefix else ""
        client = Minio(self._endpoint, access_key=self._access_key,
                       secret_key=self._secret_key, secure=self._secure)
        dest = Path(dest_dir)
        dest.mkdir(parents=True, exist_ok=True)
        for name in names:
            target = dest / name
            target.parent.mkdir(parents=True, exist_ok=True)
            client.fget_object(bucket, root + name, str(target))
        return dest

    def read_bytes(self, model_uri: str, name: str) -> bytes:
        """读取前缀下的小文件（如 _manifest.json），不下载整个模型。"""
        from minio import Minio  # noqa: PLC0415 - 惰性导入

        bucket, prefix = parse_uri(model_uri)
        client = Minio(self._endpoint, access_key=self._access_key,
                       secret_key=self._secret_key, secure=self._secure)
        response = client.get_object(bucket, f"{prefix}{name}")
        try:
            return response.read()
        finally:
            response.close()
            response.release_conn()


def parse_uri(uri: str) -> tuple[str, str]:
    """解析 s3://bucket/prefix。"""
    if not uri.startswith("s3://"):
        raise ValueError(f"unsupported uri: {uri}")
    rest = uri[len("s3://"):]
    bucket, _, prefix = rest.partition("/")
    return bucket, prefix
