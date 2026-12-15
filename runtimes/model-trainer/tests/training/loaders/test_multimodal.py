# AI-MaaS - AI Model as a Service Platform
# Copyright (c) 2026 清如许 <solomonxu@163.com>
# SPDX-License-Identifier: Apache-2.0

"""多模态（B2）：注册表登记、清单→记录映射、数据加载单测（不依赖 torch）。"""

from __future__ import annotations

from pathlib import Path

from model_trainer.config import registry
from model_trainer.training.loaders.dataset_multimodal import MultimodalDatasetLoader, to_record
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


def test_adapt_image_size_and_longest_edge() -> None:
    from model_trainer.training.strategies.vlm_lora import _adapt_image_size, _longest_edge

    assert _longest_edge({"longest_edge": 512}) == 512
    assert _longest_edge(256) == 256
    assert _longest_edge(None) is None

    class _IP:
        def __init__(self) -> None:
            self.size = {"longest_edge": 2048}
            self.max_image_size = {"longest_edge": 512}

    class _P:
        def __init__(self) -> None:
            self.image_processor = _IP()

    p = _P()
    adj = _adapt_image_size(p)
    assert p.image_processor.size["longest_edge"] == 512   # 收敛到上限
    assert adj == {"param": "image.size.longest_edge", "from": 2048, "to": 512}   # 需可上报

    class _IP2(_IP):
        def __init__(self) -> None:
            super().__init__()
            self.size = {"longest_edge": 336}              # 未越界：保持不变

    class _P2:
        def __init__(self) -> None:
            self.image_processor = _IP2()

    p2 = _P2()
    assert _adapt_image_size(p2) is None                   # 未越界：无调整（不记录）
    assert p2.image_processor.size["longest_edge"] == 336


def test_vlm_implementations_registered() -> None:
    registry.load_builtin()
    assert "vlm-lora" in registry.names(registry.STRATEGY)
    assert "multimodal" in registry.names(registry.DATASET_LOADER)
    assert "llava" in registry.names(registry.MODEL_LOADER)


def test_to_record_image_text_and_conversations(tmp_path: Path) -> None:
    rec = to_record({"image": "a.jpg", "text": "a cat"}, tmp_path)
    assert rec["image_path"] == str(tmp_path / "a.jpg") and rec["text"] == "a cat"
    conv = to_record({"image": "b.jpg",
                      "conversations": [{"from": "human", "value": "hi"}, {"from": "gpt", "value": "yo"}]},
                     tmp_path)
    assert isinstance(conv["messages"], list) and conv["messages"][0]["value"] == "hi"


def test_to_record_vqa_keys_and_basename(tmp_path: Path) -> None:
    (tmp_path / "sub").mkdir()
    (tmp_path / "sub" / "000.jpg").write_bytes(b"x")
    rec = to_record({"question": "q", "answers": "a", "file_name": "000.jpg"}, tmp_path)
    assert rec["image_path"].endswith("000.jpg")
    assert rec["text"] == "q\na"


def test_multimodal_load_records_from_zip(tmp_path: Path) -> None:
    """zip 归档内清单应被解压并解析。"""
    import io
    import zipfile

    class _ZipStore:
        def download_prefix(self, bucket: str, prefix: str, dest: Path) -> list[str]:
            base = Path(dest)
            base.mkdir(parents=True, exist_ok=True)
            buf = io.BytesIO()
            with zipfile.ZipFile(buf, "w") as z:
                z.writestr("m.jsonl", '{"image":"a.jpg","text":"hello"}\n{"image":"a.jpg","text":"world"}\n')
            (base / "data.zip").write_bytes(buf.getvalue())
            return ["data.zip"]

        def list_objects(self, bucket: str, prefix: str) -> list[str]:
            return []

        def object_size(self, bucket: str, name: str) -> int:
            return 0

    loader = MultimodalDatasetLoader()
    records, _ = loader.load_records(uri="s3://maas-datasets/datasets/tenant-0/1/v1/",
                                     storage=_ZipStore(), work=tmp_path,
                                     sampling=SamplingConfig(), max_samples=0, stream_threshold=0)
    assert [r["text"] for r in records] == ["hello", "world"]


def test_multimodal_load_records(tmp_path: Path) -> None:
    files = {"m.jsonl": '{"image":"a.jpg","text":"one"}\n{"image":"a.jpg","text":"two"}\n'}
    loader = MultimodalDatasetLoader()
    records, _ = loader.load_records(uri="s3://maas-datasets/datasets/tenant-0/1/v1/",
                                     storage=_Store(files), work=tmp_path,
                                     sampling=SamplingConfig(), max_samples=0, stream_threshold=0)
    assert [r["text"] for r in records] == ["one", "two"]
    assert records[0]["image_path"].endswith("a.jpg")
