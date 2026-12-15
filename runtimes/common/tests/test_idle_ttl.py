# AI-MaaS - AI Model as a Service Platform
# Copyright (c) 2026 清如许 <solomonxu@163.com>
# SPDX-License-Identifier: Apache-2.0

"""空闲 TTL 统一语义测试。"""

from maas_runtime.idle_ttl import resolve_idle_ttl


def test_none_inherits_and_zero_disables() -> None:
    assert resolve_idle_ttl(None, 300) == 300.0
    assert resolve_idle_ttl(0, 300) == 0.0
    assert resolve_idle_ttl(30, 300) == 30.0


def test_invalid_and_negative_fall_back_to_disabled() -> None:
    assert resolve_idle_ttl("bad", 300) == 0.0
    assert resolve_idle_ttl(-1, 300) == 0.0
