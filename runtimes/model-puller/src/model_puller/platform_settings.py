# AI-MaaS - AI Model as a Service Platform
# Copyright (c) 2026 清如许 <solomonxu@163.com>
# SPDX-License-Identifier: Apache-2.0

"""启动时从 admin-service 读取平台系统设置（HF 镜像/Token 等）。

优先级：显式环境变量/自定义值 > 平台设置 > 内置默认。
仅当未配置或仍为内置默认时，平台设置才覆盖，作为“默认值”下发。
"""

from __future__ import annotations

import logging

from maas_runtime.platform_settings import fetch_settings
from model_puller.settings import PullerSettings

logger = logging.getLogger(__name__)

_DEFAULT_HF = "https://hf-mirror.com"
_DEFAULT_MS = "https://modelscope.cn"


def _fetch_all(settings: PullerSettings) -> dict[str, str]:
    """读取 admin-service 全部设置明文；失败返回空字典（不阻断启动）。"""
    return fetch_settings(settings.admin_url, settings.tenant_id)


def apply_platform_settings(settings: PullerSettings) -> None:
    """用平台设置填充 HF/ModelScope 默认值（不覆盖显式自定义）。

    任务开始时再次调用可拾取设置页后置保存的 Token；显式环境变量/构造参数仍优先。
    """
    if not settings.admin_url:
        return
    values = _fetch_all(settings)
    if not values:
        return
    explicit = settings.model_fields_set
    if values.get("mirror.hf") and "hf_endpoint" not in explicit \
            and settings.hf_endpoint in ("", _DEFAULT_HF):
        settings.hf_endpoint = values["mirror.hf"]
    if values.get("mirror.modelscope") and "modelscope_endpoint" not in explicit \
            and settings.modelscope_endpoint in ("", _DEFAULT_MS):
        settings.modelscope_endpoint = values["mirror.modelscope"]
    if values.get("token.hf") and _should_update(
            "hf_token", settings.hf_token, explicit, settings._platform_hf_token):
        settings.hf_token = values["token.hf"]
        settings._platform_hf_token = values["token.hf"]
    if values.get("token.modelscope") and _should_update(
            "ms_token", settings.ms_token, explicit, settings._platform_ms_token):
        settings.ms_token = values["token.modelscope"]
        settings._platform_ms_token = values["token.modelscope"]
    logger.info(
        "[PULLER SETTINGS] applied platform settings hfEndpoint=%s hfToken=%s "
        "msEndpoint=%s msToken=%s",
        settings.hf_endpoint, bool(settings.hf_token), settings.modelscope_endpoint,
        bool(settings.ms_token))


def _should_update(field: str, current: str, explicit: set[str],
                   platform_value: str | None) -> bool:
    """判断平台 token 是否可写入：未显式配置，或当前值仍是上次平台下发值。"""
    return field not in explicit or (platform_value is not None and current == platform_value)
