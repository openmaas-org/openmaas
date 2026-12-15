# AI-MaaS - AI Model as a Service Platform
# Copyright (c) 2026 清如许 <solomonxu@163.com>
# SPDX-License-Identifier: Apache-2.0

"""孤儿作业容器回收：对照控制面「活跃作业」停掉已失效的作业容器。

背景：控制面（training-orchestration）重启或把作业判失败时，节点上的作业容器可能
仍在运行（占内存/显存），导致后续作业 OOM（exit 137）。本模块定期对账：
容器名形如 ``<prefix>job-<jobId>``；若 jobId 不在活跃集合中，则强制移除容器。

安全：控制面不可达（返回 None）时**跳过本轮**，避免误杀在跑作业。
"""

from __future__ import annotations

import json
import logging
import urllib.request
from typing import Any, Optional

logger = logging.getLogger(__name__)

_JOB_MARK = "job-"


def orphan_job_ids(names: list[str], prefix: str, active: set[str]) -> list[str]:
    """从容器名识别孤儿作业 ID：``<prefix>job-<id>`` 且 id 不在 active。"""
    out: list[str] = []
    for name in names:
        if not name.startswith(prefix + _JOB_MARK):
            continue
        job_id = name[len(prefix) + len(_JOB_MARK):]
        if job_id and job_id not in active:
            out.append(job_id)
    return out


class JobReconciler:
    """作业容器对账器（node-agent）。"""

    def __init__(self, settings: Any, docker_manager: Any) -> None:
        self._settings = settings
        self._docker = docker_manager

    def fetch_active_ids(self) -> Optional[set[str]]:
        """拉取控制面活跃作业 ID；失败返回 None（跳过本轮）。"""
        base = getattr(self._settings, "training_url", "") or ""
        if not base:
            return None
        url = base.rstrip("/") + "/internal/training-jobs/active-ids"
        headers = {"Accept": "application/json"}
        token = getattr(self._settings, "internal_token", "") or ""
        if token:
            headers["X-Internal-Token"] = token
        try:
            req = urllib.request.Request(url, headers=headers, method="GET")
            data = json.loads(urllib.request.urlopen(req, timeout=5).read())
            return {str(x) for x in (data.get("data") or [])}
        except Exception as ex:  # noqa: BLE001 - 控制面不可达则不回收
            logger.warning("[JOB RECONCILE] active-ids unavailable: %s", ex)
            return None

    def reconcile(self) -> int:
        """对账并强制移除孤儿作业容器；返回移除数量。"""
        active = self.fetch_active_ids()
        if active is None:
            return 0
        prefix = getattr(self._settings, "component_prefix", "maas-")
        containers = self._docker.list_managed()
        names = [c.name for c in containers]
        orphans = set(orphan_job_ids(names, prefix, active))
        removed = 0
        for c in containers:
            if c.name not in {prefix + _JOB_MARK + oid for oid in orphans}:
                continue
            try:
                c.remove(force=True)
                removed += 1
                logger.warning("[JOB RECONCILE] removed orphan job container name=%s", c.name)
            except Exception as ex:  # noqa: BLE001
                logger.warning("[JOB RECONCILE] remove failed name=%s: %s", c.name, ex)
        return removed
