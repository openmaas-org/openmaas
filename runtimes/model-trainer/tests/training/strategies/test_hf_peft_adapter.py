# AI-MaaS - AI Model as a Service Platform
# Copyright (c) 2026 清如许 <solomonxu@163.com>
# SPDX-License-Identifier: Apache-2.0

"""HF PEFT adapter 元数据测试。"""

from __future__ import annotations

import json
from types import SimpleNamespace

from model_trainer.training.strategies.hf_peft import HfPeftStrategy


def test_adapter_base_rewritten_to_platform_uri(tmp_path) -> None:
    """临时训练路径应改写为可移植基模 URI。"""
    adapter = tmp_path / "adapter"
    adapter.mkdir()
    config = adapter / "adapter_config.json"
    config.write_text(json.dumps({"base_model_name_or_path": "/tmp/maas-train/7/base"}), encoding="utf-8")
    ctx = SimpleNamespace(spec=SimpleNamespace(baseModelUri="s3://maas-models/base-models/tenant-0/Qwen/Qwen2.5-0.5B/main/"))
    HfPeftStrategy._normalize_adapter_base(ctx, adapter)
    saved = json.loads(config.read_text(encoding="utf-8"))
    assert saved["base_model_name_or_path"].startswith("s3://maas-models/")
