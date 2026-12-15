# AI-MaaS - AI Model as a Service Platform
# Copyright (c) 2026 清如许 <solomonxu@163.com>
# SPDX-License-Identifier: Apache-2.0

"""兼容导出：共享缓存已下沉到 ``maas_runtime.model_cache``。"""

from maas_runtime.model_cache import ModelCache

__all__ = ["ModelCache"]
