# AI-MaaS - AI Model as a Service Platform
# Copyright (c) 2026 清如许 <solomonxu@163.com>
# SPDX-License-Identifier: Apache-2.0

"""临时文件清理：删除扫描根前缀下的下载/解压残留（.part/.tmp/... 与隐藏文件）。"""

from __future__ import annotations

import logging

logger = logging.getLogger(__name__)

TEMP_SUFFIXES = (".part", ".tmp", ".incomplete", ".partial", ".download", ".crdownload")


def is_temp(name: str) -> bool:
    """判断对象名是否为临时/残留文件。"""
    base = name.rsplit("/", 1)[-1]
    if base.startswith("."):
        return True
    lower = base.lower()
    return any(lower.endswith(suffix) for suffix in TEMP_SUFFIXES)


def cleanup_temp(storage, bucket: str, root_key: str) -> list[str]:
    """删除临时对象，返回已删除键列表（失败忽略，不影响扫描）。"""
    removed: list[str] = []
    try:
        keys = storage.list_objects(bucket, root_key)
    except Exception as ex:  # noqa: BLE001
        logger.warning("[SCANNER CLEANUP] list failed: %s", ex)
        return removed
    for key in keys:
        if is_temp(key):
            try:
                storage.remove(bucket, key)
                removed.append(key)
            except Exception as ex:  # noqa: BLE001
                logger.warning("[SCANNER CLEANUP] remove failed key=%s: %s", key, ex)
    if removed:
        logger.info("[SCANNER CLEANUP] removed %d temp objects", len(removed))
    return removed
