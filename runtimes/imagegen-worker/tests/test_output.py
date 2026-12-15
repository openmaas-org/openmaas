# AI-MaaS - AI Model as a Service Platform
# Copyright (c) 2026 清如许 <solomonxu@163.com>
# SPDX-License-Identifier: Apache-2.0

"""输出上传与水印后处理单测。"""

from __future__ import annotations

import pytest

from imagegen_worker import output as output_module
from imagegen_worker.output import OutputWriter, build_key
from imagegen_worker.nsfw import NsfwResult
from imagegen_worker.postprocess import NsfwBlocked, PostprocessError, postprocess
from imagegen_worker.settings import ImageGenSettings


def test_build_key_normalizes_and_rejects_traversal() -> None:
    assert build_key("images/1/", "t1") == "images/1/t1.png"
    assert build_key("/images/./1/", "t1") == "images/1/t1.png"
    with pytest.raises(ValueError):
        build_key("images/../secret", "t1")
    from imagegen_worker.output import build_snapshot_key
    assert build_snapshot_key("images/1/", "t1", 7) == "images/1/snapshots/step-0007.png"


def test_output_writer_uploads_and_returns_uri(tmp_path, monkeypatch) -> None:
    calls = {}

    class FakeStorage:
        def __init__(self, *args, **kwargs):
            pass

        def ensure_bucket(self, bucket):
            calls["bucket"] = bucket

        def put_bytes(self, bucket, key, data, content_type):
            calls.update(bucket=bucket, key=key, data=data, content_type=content_type)

    monkeypatch.setattr(output_module, "MinioStorage", FakeStorage)
    settings = ImageGenSettings(models_cache=tmp_path, minio_endpoint="localhost:9000",
                                minio_access_key="a", minio_secret_key="b")
    info = OutputWriter(settings).write("t1", "images/1/", "maas-models", b"png")

    assert info.uri == "s3://maas-models/images/1/t1.png"
    assert info.size_bytes == 3
    assert calls["content_type"] == "image/png"


def test_watermark_changes_png_and_nsfw_fails_closed(tmp_path) -> None:
    from PIL import Image
    from io import BytesIO

    image = Image.new("RGB", (64, 64), (20, 30, 40))
    buffer = BytesIO()
    image.save(buffer, format="PNG")
    settings = ImageGenSettings(models_cache=tmp_path, minio_endpoint="localhost:9000",
                                minio_access_key="a", minio_secret_key="b")

    data, applied = postprocess(buffer.getvalue(), watermark=True, nsfw=False,
                                settings=settings)
    assert applied and data != buffer.getvalue()
    assert Image.open(BytesIO(data)).size == (64, 64)

    with pytest.raises(PostprocessError):
        postprocess(buffer.getvalue(), watermark=False, nsfw=True, settings=settings)


class _FakeNsfw:
    def __init__(self, blocked: bool, score: float = 0.0) -> None:
        self.blocked = blocked
        self.score = score

    def classify(self, data: bytes) -> NsfwResult:
        return NsfwResult(self.blocked, self.score, "nsfw" if self.blocked else "normal")


def test_nsfw_classifier_gate(tmp_path) -> None:
    from PIL import Image
    from io import BytesIO
    image = Image.new("RGB", (32, 32), (1, 2, 3))
    buffer = BytesIO()
    image.save(buffer, format="PNG")
    settings = ImageGenSettings(models_cache=tmp_path, minio_endpoint="localhost:9000",
                                minio_access_key="a", minio_secret_key="b")

    _, applied = postprocess(buffer.getvalue(), watermark=False, nsfw=True,
                             settings=settings, classifier=_FakeNsfw(False, 0.1))
    assert applied is False
    with pytest.raises(NsfwBlocked):
        postprocess(buffer.getvalue(), watermark=False, nsfw=True,
                    settings=settings, classifier=_FakeNsfw(True, 0.99))
