# AI-MaaS - AI Model as a Service Platform
# Copyright (c) 2026 清如许 <solomonxu@163.com>
# SPDX-License-Identifier: Apache-2.0

"""孤儿作业容器识别单测。"""

from __future__ import annotations

from node_agent.job_reconciler import orphan_job_ids


def test_orphan_detection() -> None:
    names = ["maas-job-100", "maas-job-200", "maas-node-agent", "maas-job-300", "other-job-9"]
    assert orphan_job_ids(names, "maas-", {"100", "300"}) == ["200"]


def test_prefix_and_non_job_ignored() -> None:
    assert orphan_job_ids(["maas-image-builder-x", "job-1"], "maas-", set()) == []


def test_all_active_none_orphan() -> None:
    assert orphan_job_ids(["maas-job-1", "maas-job-2"], "maas-", {"1", "2"}) == []
