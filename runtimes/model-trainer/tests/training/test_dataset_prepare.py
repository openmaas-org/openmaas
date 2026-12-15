# AI-MaaS - AI Model as a Service Platform
# Copyright (c) 2026 清如许 <solomonxu@163.com>
# SPDX-License-Identifier: Apache-2.0

"""数据集准备单测：数据集 URI 为前缀时按前缀下载并选出文本文件。"""

from __future__ import annotations

from pathlib import Path
from types import SimpleNamespace

import pytest

from maas_runtime.training import TrainConfig
from model_trainer.training.runner import LoRATrainer


class _FakeStorage:
    def __init__(self, files: dict[str, str]) -> None:
        self._files = files
        self.prefixes: list[str] = []

    def download_prefix(self, bucket: str, prefix: str, dest: str | Path) -> list[str]:
        self.prefixes.append(prefix)
        base = Path(dest)
        base.mkdir(parents=True, exist_ok=True)
        names: list[str] = []
        for name, content in self._files.items():
            target = base / name
            target.parent.mkdir(parents=True, exist_ok=True)
            target.write_text(content, encoding="utf-8")
            names.append(name)
        return names

    def list_objects(self, bucket: str, prefix: str) -> list[str]:
        """返回前缀下的对象 key（用于流式对象挑选）。"""
        return [prefix + name for name in self._files]

    def object_size(self, bucket: str, name: str) -> int:
        return len(self._files.get(name.split("/")[-1], ""))


def _trainer(files: dict[str, str], work: Path) -> tuple[LoRATrainer, _FakeStorage]:
    storage = _FakeStorage(files)
    trainer = LoRATrainer(TrainConfig(), storage, work, max_samples=2)
    return trainer, storage


def test_prepare_texts_downloads_prefix(tmp_path: Path) -> None:
    files = {
        "_manifest.json": "{}",
        "README.md": "readme",
        "multiturn_chat_0.8M.json": '{"instruction":"a"}\n{"instruction":"b"}\n{"instruction":"c"}\n',
    }
    trainer, storage = _trainer(files, tmp_path)
    spec = SimpleNamespace(datasetUri="s3://maas-datasets/datasets/tenant-0/1/v1/")
    texts = trainer._prepare_texts(spec)  # noqa: SLF001
    assert storage.prefixes == ["datasets/tenant-0/1/v1/"]
    assert texts == ["a", "b"]


def test_prepare_texts_without_text_file_raises(tmp_path: Path) -> None:
    trainer, _ = _trainer({"_manifest.json": "{}", "README.md": "r"}, tmp_path)
    spec = SimpleNamespace(datasetUri="s3://maas-datasets/datasets/tenant-0/1/v1/")
    with pytest.raises(ValueError, match="未找到可用文本文件"):
        trainer._prepare_texts(spec)  # noqa: SLF001


def test_load_records_wraps_text(tmp_path: Path) -> None:
    """通用样本接口：文本场景返回 [{"text": ...}]。"""
    from model_trainer.config import registry

    trainer, storage = _trainer({"d.jsonl": '{"text":"a"}\n{"text":"b"}\n{"text":"c"}\n'}, tmp_path)
    registry.load_builtin()
    loader = registry.get(registry.DATASET_LOADER, "text")
    spec = SimpleNamespace(datasetUri="s3://maas-datasets/datasets/tenant-0/1/v1/")
    records, _ = loader.load_records(uri=spec.datasetUri, storage=storage, work=tmp_path,
                                     sampling=trainer._sampling, max_samples=2, stream_threshold=0)
    assert [r["text"] for r in records] == ["a", "b"]


def test_json_array_size_guard(tmp_path: Path, monkeypatch) -> None:
    """超大 JSON 数组应被护栏拒绝，避免整文件入内存。"""
    from model_trainer.training.loaders.dataset_text import _read_text_rows
    from model_trainer.training.sampling import SamplingConfig

    big = tmp_path / "big.json"
    big.write_text("[" + "a" * (2 * 1024 * 1024), encoding="utf-8")
    monkeypatch.setenv("MAAS_TEXT_ARRAY_MAX_MB", "1")
    with pytest.raises(ValueError, match="JSON 数组过大"):
        _read_text_rows(big, [], sampling=SamplingConfig(), max_samples=0)


def test_pick_parquet_prefers_data_dir(tmp_path: Path) -> None:
    """parquet 选择优先 data/ 目录，忽略 metadata/。"""
    from model_trainer.training.runner import _pick_parquet_files

    (tmp_path / "data").mkdir()
    (tmp_path / "metadata").mkdir()
    (tmp_path / "data" / "train-00000.parquet").write_bytes(b"x")
    (tmp_path / "metadata" / "train-00000.parquet").write_bytes(b"x")
    names = ["README.md", "data/train-00000.parquet", "metadata/train-00000.parquet"]
    picked = _pick_parquet_files(tmp_path, names)
    assert [p.name for p in picked] == ["train-00000.parquet"]
    assert picked[0].parent.name == "data"
