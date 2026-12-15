# AI-MaaS - AI Model as a Service Platform
# Copyright (c) 2026 清如许 <solomonxu@163.com>
# SPDX-License-Identifier: Apache-2.0

"""运行时能力声明单测：NODE_REGISTER 必须上报可承接的推理后端。"""

from __future__ import annotations

from inference_worker.main import _capabilities


def test_capabilities_declare_backends() -> None:
    caps = _capabilities()
    assert caps.backends == ["vllm", "transformers", "llama-cpp", "dry-run"]
