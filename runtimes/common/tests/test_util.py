# AI-MaaS - AI Model as a Service Platform
# Copyright (c) 2026 清如许 <solomonxu@163.com>
# SPDX-License-Identifier: Apache-2.0

"""进度百分比口径测试。"""

from maas_runtime.util import clamp_int_percent, clamp_percent


def test_clamp_percent_bounds():
    assert clamp_percent(50, 100) == 50.0
    assert clamp_percent(0, 100) == 0.0
    assert clamp_percent(100, 100) == 100.0
    # 累计越界（累计字节 / 单文件大小）→ 钳制 100
    assert clamp_percent(68643979264, 34023114720) == 100.0
    assert clamp_int_percent(68643979264, 34023114720) == 100


def test_clamp_percent_no_total():
    assert clamp_percent(10, 0) == 0.0
    assert clamp_int_percent(10, -1) == 0
