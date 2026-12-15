# AI-MaaS - AI Model as a Service Platform
# Copyright (c) 2026 清如许 <solomonxu@163.com>
# SPDX-License-Identifier: Apache-2.0

"""C1 嵌入/重排：注册、句对/三元组归一化、数据加载单测（不依赖 sentence-transformers）。"""

from __future__ import annotations

from pathlib import Path

from model_trainer.config import registry
from model_trainer.training.loaders.dataset_pair import PairDatasetLoader, to_record
from model_trainer.training.sampling import SamplingConfig


class _Store:
    def __init__(self, files: dict[str, str]) -> None:
        self.files = files

    def download_prefix(self, bucket: str, prefix: str, dest: Path) -> list[str]:
        base = Path(dest)
        base.mkdir(parents=True, exist_ok=True)
        names: list[str] = []
        for name, content in self.files.items():
            (base / name).write_text(content, encoding="utf-8")
            names.append(name)
        return names

    def list_objects(self, bucket: str, prefix: str) -> list[str]:
        return [prefix + n for n in self.files]

    def object_size(self, bucket: str, name: str) -> int:
        return len(self.files.get(name.split("/")[-1], ""))


def test_c1_implementations_registered() -> None:
    registry.load_builtin()
    assert "pair" in registry.names(registry.DATASET_LOADER)
    assert "st" in registry.names(registry.MODEL_LOADER)
    assert "embedding-sft" in registry.names(registry.STRATEGY)
    assert "reranker-sft" in registry.names(registry.STRATEGY)


def test_to_record_triplet_and_pair_label() -> None:
    tri = to_record({"query": "q", "positive": "p", "negative": "n"})
    assert tri == {"query": "q", "positive": "p", "negative": "n"}
    pair = to_record({"sentence1": "a", "sentence2": "b", "label": 1})
    assert pair["text_a"] == "a" and pair["text_b"] == "b" and pair["label"] == 1.0


def test_pair_load_records(tmp_path: Path) -> None:
    files = {"p.jsonl": '{"query":"q1","positive":"p1","negative":"n1"}\n'
                        '{"query":"q2","positive":"p2","negative":"n2"}\n'}
    records, _ = PairDatasetLoader().load_records(uri="s3://maas-datasets/datasets/tenant-0/1/v1/",
                                                  storage=_Store(files), work=tmp_path,
                                                  sampling=SamplingConfig(), max_samples=0,
                                                  stream_threshold=0)
    assert [r["query"] for r in records] == ["q1", "q2"]
