# AI-MaaS - AI Model as a Service Platform
# Copyright (c) 2026 清如许 <solomonxu@163.com>
# SPDX-License-Identifier: Apache-2.0

"""平台系统设置读取（admin-service 内部接口）。

供各运行时启动时加载 HF 镜像/Token 等默认值；失败不阻断启动。
"""

from __future__ import annotations

import json
import logging
import os
import urllib.request

logger = logging.getLogger(__name__)

DEFAULT_HF = "https://hf-mirror.com"
DEFAULT_MS = "https://modelscope.cn"
_TIMEOUT_S = 3.0


def fetch_settings(admin_url: str, tenant_id: int = 0) -> dict[str, str]:
    """读取 admin-service 全部设置明文；未配置或失败返回空字典。

    :param admin_url: admin-service 内部地址（空则跳过）
    :param tenant_id: 租户 ID
    :return: 键值映射
    """
    if not admin_url:
        return {}
    url = f"{admin_url.rstrip('/')}/internal/admin/settings/all?tenantId={tenant_id}"
    try:
        with urllib.request.urlopen(url, timeout=_TIMEOUT_S) as resp:  # noqa: S310 - 内部地址
            body = json.loads(resp.read().decode("utf-8"))
        data = body.get("data") if isinstance(body, dict) else None
        return {str(k): str(v) for k, v in data.items()} if isinstance(data, dict) else {}
    except Exception as ex:  # noqa: BLE001 - 平台未就绪时保持默认
        logger.warning("[RUNTIME SETTINGS] fetch platform settings failed: %s", ex)
        return {}


def apply_env_defaults(values: dict[str, str]) -> None:
    """将平台设置作为环境变量默认值导出（不覆盖显式环境变量）。

    mirror.hf → HF_ENDPOINT，token.hf → HF_TOKEN，
    mirror.modelscope → MODELSCOPE_ENDPOINT，token.modelscope → MODELSCOPE_API_TOKEN。
    """
    if not values:
        return
    if values.get("mirror.hf"):
        os.environ.setdefault("HF_ENDPOINT", values["mirror.hf"])
    if values.get("token.hf"):
        os.environ.setdefault("HF_TOKEN", values["token.hf"])
    if values.get("mirror.modelscope"):
        os.environ.setdefault("MODELSCOPE_ENDPOINT", values["mirror.modelscope"])
    if values.get("token.modelscope"):
        os.environ.setdefault("MODELSCOPE_API_TOKEN", values["token.modelscope"])
