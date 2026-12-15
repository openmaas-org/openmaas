# AI-MaaS - AI Model as a Service Platform
# Copyright (c) 2026 清如许 <solomonxu@163.com>
# SPDX-License-Identifier: Apache-2.0

"""兼容导出：共享缓存 GC 已下沉到 ``maas_runtime.model_cache_gc``。"""

from maas_runtime.model_cache_gc import ModelCacheGC

__all__ = ["ModelCacheGC"]
