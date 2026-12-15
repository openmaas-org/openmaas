# AI-MaaS - AI Model as a Service Platform
# Copyright (c) 2026 清如许 <solomonxu@163.com>
# SPDX-License-Identifier: Apache-2.0

"""启动时从 admin-service 读取平台系统设置（HF/ModelScope 镜像、Token）。

优先级：显式环境变量/自定义值 > 平台设置 > 内置默认。
"""

from __future__ import annotations

import logging

from maas_runtime.platform_settings import apply_env_defaults, fetch_settings

from dataset_importer.settings import ImporterSettings

logger = logging.getLogger(__name__)

_DEFAULT_HF = "https://hf-mirror.com"
_DEFAULT_MS = "https://modelscope.cn"


def apply_platform_settings(settings: ImporterSettings) -> None:
    """用平台设置填充 HF/ModelScope 镜像与 Token 默认值（不覆盖显式自定义）。"""
    values = fetch_settings(settings.admin_url, settings.tenant_id)
    if values:
        if values.get("mirror.hf") and settings.hf_endpoint in ("", _DEFAULT_HF):
            settings.hf_endpoint = values["mirror.hf"]
        if values.get("token.hf") and not settings.hf_token:
            settings.hf_token = values["token.hf"]
        if values.get("mirror.modelscope") and settings.modelscope_endpoint in ("", _DEFAULT_MS):
            settings.modelscope_endpoint = values["mirror.modelscope"]
        if values.get("token.modelscope") and not settings.modelscope_token:
            settings.modelscope_token = values["token.modelscope"]
    apply_env_defaults(values)
    if values:
        logger.info("[IMPORTER SETTINGS] applied platform settings hfEndpoint=%s hfToken=%s "
                    "msEndpoint=%s msToken=%s",
                    settings.hf_endpoint, bool(settings.hf_token),
                    settings.modelscope_endpoint, bool(settings.modelscope_token))
