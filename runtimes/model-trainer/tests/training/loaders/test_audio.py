# AI-MaaS - AI Model as a Service Platform
# Copyright (c) 2026 清如许 <solomonxu@163.com>
# SPDX-License-Identifier: Apache-2.0

"""音频模态（B1）：注册表登记、清单→记录映射、数据加载单测（不依赖 torch）。"""

from __future__ import annotations

from pathlib import Path

from model_trainer.config import registry
from model_trainer.training.loaders.dataset_audio import AudioDatasetLoader, to_record
from model_trainer.training.sampling import SamplingConfig


class _Store:
    def __init__(self, files: dict[str, str]) -> None:
        self.files = files

    def download_prefix(self, bucket: str, prefix: str, dest: Path) -> list[str]:
        base = Path(dest)
        base.mkdir(parents=True, exist_ok=True)
        names: list[str] = []
        for name, content in self.files.items():
            target = base / name
            target.parent.mkdir(parents=True, exist_ok=True)
            target.write_text(content, encoding="utf-8")
            names.append(name)
        return names

    def list_objects(self, bucket: str, prefix: str) -> list[str]:
        return [prefix + n for n in self.files]

    def object_size(self, bucket: str, name: str) -> int:
        return len(self.files.get(name.split("/")[-1], ""))


def test_audio_implementations_registered() -> None:
    registry.load_builtin()
    assert "whisper-lora" in registry.names(registry.STRATEGY)
    assert "audio" in registry.names(registry.DATASET_LOADER)
    assert "whisper" in registry.names(registry.MODEL_LOADER)


def test_to_record_resolves_relative_path(tmp_path: Path) -> None:
    rec = to_record({"audio": "a.wav", "text": "hi"}, tmp_path)
    assert rec["audio_path"] == str(tmp_path / "a.wav")
    assert rec["text"] == "hi"
    # 字段兼容：file/sentence
    rec2 = to_record({"file": "/abs/a.wav", "sentence": "yo"}, tmp_path)
    assert rec2["audio_path"] == "/abs/a.wav" and rec2["text"] == "yo"


def test_audio_load_records(tmp_path: Path) -> None:
    files = {"m.jsonl": '{"audio":"a.wav","text":"hello"}\n{"audio":"a.wav","text":"world"}\n'}
    loader = AudioDatasetLoader()
    records, _ = loader.load_records(uri="s3://maas-datasets/datasets/tenant-0/1/v1/",
                                     storage=_Store(files), work=tmp_path,
                                     sampling=SamplingConfig(), max_samples=0, stream_threshold=0)
    assert [r["text"] for r in records] == ["hello", "world"]
    assert records[0]["audio_path"].endswith("a.wav")


def test_audio_load_records_json_array(tmp_path: Path) -> None:
    """清单为 JSON 数组（整文件）时也应解析。"""
    files = {"ds.json": '[{"audio":"0.wav","text":"hi there"}]'}
    loader = AudioDatasetLoader()
    records, _ = loader.load_records(uri="s3://maas-datasets/datasets/tenant-0/1/v1/",
                                     storage=_Store(files), work=tmp_path,
                                     sampling=SamplingConfig(), max_samples=0, stream_threshold=0)
    assert [r["text"] for r in records] == ["hi there"]
    assert records[0]["audio_path"].endswith("0.wav")
