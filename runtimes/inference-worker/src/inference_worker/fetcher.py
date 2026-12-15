# AI-MaaS - AI Model as a Service Platform
# Copyright (c) 2026 清如许 <solomonxu@163.com>
# SPDX-License-Identifier: Apache-2.0

"""兼容导出：MinIO 下载器已下沉到 ``maas_runtime.minio_fetcher``。"""

from maas_runtime.minio_fetcher import MinioFetcher, parse_uri

__all__ = ["MinioFetcher", "parse_uri"]
