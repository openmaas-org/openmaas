# AI-MaaS - AI Model as a Service Platform
# Copyright (c) 2026 清如许 <solomonxu@163.com>
# SPDX-License-Identifier: Apache-2.0

import os
import time

from node_agent.log_store import LogStore


def test_append_tail_search_cleanup(tmp_path):
    store = LogStore(str(tmp_path), retention_days=7)
    store.append("infer-worker-1", "stdout", "INFO server started")
    store.append("infer-worker-1", "stdout", "ERROR failed to load")
    store.append("infer-worker-1", "stderr", "DEBUG detail")

    assert len(store.tail("infer-worker-1", 2)) == 2

    hits, total = store.search("infer-worker-1", keyword="error")
    assert total == 1 and "ERROR" in hits[0]

    level_hits, level_total = store.search("infer-worker-1", level="DEBUG")
    assert level_total == 1

    # 过期清理
    old = tmp_path / "infer-worker-1" / "stdout.log"
    past = time.time() - 10 * 86400
    os.utime(old, (past, past))
    assert store.cleanup() >= 1
