# AI-MaaS - AI Model as a Service Platform
# Copyright (c) 2026 清如许 <solomonxu@163.com>
# SPDX-License-Identifier: Apache-2.0

"""平台设置加载测试。"""

from __future__ import annotations

from model_puller import platform_settings
from model_puller.settings import PullerSettings


def test_apply_overrides_defaults(monkeypatch) -> None:
    monkeypatch.setattr(platform_settings, "_fetch_all", lambda s: {
        "mirror.hf": "https://hf.internal",
        "token.hf": "hf_secret",
        "mirror.modelscope": "https://ms.internal",
        "token.modelscope": "ms_secret",
    })
    settings = PullerSettings(admin_url="http://admin:8090", _env_file=None)
    platform_settings.apply_platform_settings(settings)
    assert settings.hf_endpoint == "https://hf.internal"
    assert settings.hf_token == "hf_secret"
    assert settings.modelscope_endpoint == "https://ms.internal"
    assert settings.ms_token == "ms_secret"


def test_explicit_values_win(monkeypatch) -> None:
    monkeypatch.setattr(platform_settings, "_fetch_all", lambda s: {
        "mirror.hf": "https://hf.internal",
        "token.hf": "hf_secret",
        "token.modelscope": "ms_secret",
    })
    settings = PullerSettings(admin_url="http://admin:8090",
                              hf_endpoint="https://custom.example",
                              hf_token="env-token", ms_token="env-ms-token",
                              _env_file=None)
    platform_settings.apply_platform_settings(settings)
    assert settings.hf_endpoint == "https://custom.example"
    assert settings.hf_token == "env-token"
    assert settings.ms_token == "env-ms-token"


def test_refresh_tokens_picks_up_settings_saved_after_start(monkeypatch) -> None:
    """设置页后置保存 Token：任务开始时 refresh 应覆盖启动时读到的旧值。"""
    values = {"token.hf": "hf-old", "token.modelscope": "ms-old"}
    monkeypatch.setattr(platform_settings, "_fetch_all", lambda s: dict(values))
    settings = PullerSettings(admin_url="http://admin:8090", _env_file=None)
    platform_settings.apply_platform_settings(settings)
    assert settings.hf_token == "hf-old" and settings.ms_token == "ms-old"

    values["token.hf"] = "hf-new"
    values["token.modelscope"] = "ms-new"
    platform_settings.apply_platform_settings(settings)
    assert settings.hf_token == "hf-new"
    assert settings.ms_token == "ms-new"


def test_no_admin_url_no_fetch(monkeypatch) -> None:
    called = {"n": 0}

    def boom(_s):
        called["n"] += 1
        return {}

    monkeypatch.setattr(platform_settings, "_fetch_all", boom)
    platform_settings.apply_platform_settings(PullerSettings(_env_file=None))
    assert called["n"] == 0
