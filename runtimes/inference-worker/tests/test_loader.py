# AI-MaaS - AI Model as a Service Platform
# Copyright (c) 2026 清如许 <solomonxu@163.com>
# SPDX-License-Identifier: Apache-2.0

"""loader 单测：本地化、兼容性校验、缺失 adapter 不静默退化。"""

from __future__ import annotations

import json
from pathlib import Path

import pytest

from inference_worker.loader import ModelLoadError, ModelLoader


class _FakeFetcher:
    def __init__(self, files: dict[str, str]) -> None:
        self._files = files
        self.calls: list[tuple[str, str]] = []

    def download(self, uri: str, dest_dir: str | Path) -> Path:
        self.calls.append((uri, str(dest_dir)))
        dest = Path(dest_dir)
        dest.mkdir(parents=True, exist_ok=True)
        for name, content in self._files.items():
            (dest / name).write_text(content, encoding="utf-8")
        return dest


def test_ensure_local_from_s3(tmp_path: Path) -> None:
    fetcher = _FakeFetcher({"config.json": "{}"})
    loader = ModelLoader(fetcher, tmp_path, tenant_id=0)
    local = loader.ensure_base_model_local("s3://maas-models/base/1/main/", "ep1")
    assert Path(local, "config.json").exists()
    assert fetcher.calls and fetcher.calls[0][0].startswith("s3://")


def test_ensure_lora_missing_local_raises(tmp_path: Path) -> None:
    loader = ModelLoader(_FakeFetcher({}), tmp_path)
    with pytest.raises(ModelLoadError, match="not found"):
        loader.ensure_lora_local(str(tmp_path / "nope"), "ep1")


def test_validate_lora_requires_adapter_config(tmp_path: Path) -> None:
    base = tmp_path / "base"
    base.mkdir()
    lora = tmp_path / "lora"
    lora.mkdir()
    loader = ModelLoader(_FakeFetcher({}), tmp_path)
    with pytest.raises(ModelLoadError, match="adapter_config.json"):
        loader.validate_lora_compatible(str(base), str(lora))


def test_validate_lora_compatible_ok(tmp_path: Path) -> None:
    base = tmp_path / "Qwen2.5-0.5B"
    base.mkdir()
    lora = tmp_path / "lora"
    lora.mkdir()
    (lora / "adapter_config.json").write_text(
        json.dumps({"base_model_name_or_path": "Qwen/Qwen2.5-0.5B"}), encoding="utf-8")
    loader = ModelLoader(_FakeFetcher({}), tmp_path)
    loader.validate_lora_compatible(str(base), str(lora))
