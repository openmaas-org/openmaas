# AI-MaaS - AI Model as a Service Platform
# Copyright (c) 2026 清如许 <solomonxu@163.com>
# SPDX-License-Identifier: Apache-2.0

"""dataset-importer 平台设置加载测试。"""

from __future__ import annotations

from dataset_importer import platform_settings
from dataset_importer.settings import ImporterSettings


def test_apply_overrides_defaults(monkeypatch) -> None:
    monkeypatch.setattr(platform_settings, "fetch_settings",
                        lambda url, tenant: {"mirror.hf": "https://hf.internal", "token.hf": "hf_x"})
    settings = ImporterSettings(admin_url="http://admin:8090", _env_file=None)
    platform_settings.apply_platform_settings(settings)
    assert settings.hf_endpoint == "https://hf.internal"
    assert settings.hf_token == "hf_x"


def test_explicit_values_win(monkeypatch) -> None:
    monkeypatch.setattr(platform_settings, "fetch_settings",
                        lambda url, tenant: {"mirror.hf": "https://hf.internal", "token.hf": "hf_x"})
    settings = ImporterSettings(admin_url="http://admin:8090",
                                hf_endpoint="https://custom.example", hf_token="env-token",
                                _env_file=None)
    platform_settings.apply_platform_settings(settings)
    assert settings.hf_endpoint == "https://custom.example"
    assert settings.hf_token == "env-token"
