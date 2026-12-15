# AI-MaaS - AI Model as a Service Platform
# Copyright (c) 2026 清如许 <solomonxu@163.com>
# SPDX-License-Identifier: Apache-2.0

"""平台设置公共读取测试。"""

from __future__ import annotations

import os

from maas_runtime import platform_settings


def test_fetch_without_url_returns_empty(monkeypatch) -> None:
    called = {"n": 0}

    def boom(*a, **k):
        called["n"] += 1

    monkeypatch.setattr(platform_settings.urllib.request, "urlopen", boom)
    assert platform_settings.fetch_settings("", 0) == {}
    assert called["n"] == 0


def test_apply_env_defaults_sets_env(monkeypatch) -> None:
    for key in ("HF_ENDPOINT", "HF_TOKEN", "MODELSCOPE_ENDPOINT",
                "MODELSCOPE_API_TOKEN"):
        monkeypatch.delenv(key, raising=False)
    platform_settings.apply_env_defaults({
        "mirror.hf": "https://hf.internal",
        "token.hf": "hf_secret",
        "mirror.modelscope": "https://ms.internal",
        "token.modelscope": "ms_secret",
    })
    assert os.environ["HF_ENDPOINT"] == "https://hf.internal"
    assert os.environ["HF_TOKEN"] == "hf_secret"
    assert os.environ["MODELSCOPE_ENDPOINT"] == "https://ms.internal"
    assert os.environ["MODELSCOPE_API_TOKEN"] == "ms_secret"


def test_apply_env_defaults_does_not_override(monkeypatch) -> None:
    monkeypatch.setenv("HF_ENDPOINT", "https://explicit.example")
    platform_settings.apply_env_defaults({"mirror.hf": "https://hf.internal"})
    assert os.environ["HF_ENDPOINT"] == "https://explicit.example"
