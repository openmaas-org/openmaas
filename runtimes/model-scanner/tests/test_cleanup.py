# AI-MaaS - AI Model as a Service Platform
# Copyright (c) 2026 清如许 <solomonxu@163.com>
# SPDX-License-Identifier: Apache-2.0

"""临时文件清理测试。"""

from model_scanner.cleanup import cleanup_temp, is_temp


class FakeStorage:
    def __init__(self, objects: dict[str, bytes]) -> None:
        self.objects = dict(objects)
        self.removed: list[str] = []

    def list_objects(self, bucket: str, prefix: str) -> list[str]:
        return sorted(k for k in self.objects if k.startswith(prefix))

    def remove(self, bucket: str, key: str) -> None:
        self.objects.pop(key, None)
        self.removed.append(key)


def test_is_temp():
    assert is_temp("p/model.safetensors.part")
    assert is_temp("p/.DS_Store")
    assert is_temp("p/x.tmp")
    assert not is_temp("p/model.safetensors")
    assert not is_temp("p/_manifest.json")


def test_cleanup_removes_only_temp():
    storage = FakeStorage({
        "p/model.safetensors": b"w",
        "p/model.safetensors.part": b"w",
        "p/.hidden": b"x",
        "p/sub/y.tmp": b"x",
    })
    removed = cleanup_temp(storage, "b", "p/")
    assert sorted(removed) == ["p/.hidden", "p/model.safetensors.part", "p/sub/y.tmp"]
    assert "p/model.safetensors" in storage.objects
