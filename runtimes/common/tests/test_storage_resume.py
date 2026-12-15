"""可恢复上传（multipart resume）：中断后仅补未完成分片。"""

import types
from pathlib import Path

from maas_runtime.storage import MinioStorage


class _FakeClient:
    def __init__(self):
        self.parts = {}
        self.uploads = {}
        self.completed = None
        self.fail_on = None

    def _create_multipart_upload(self, bucket, obj, headers):
        self.uploads[obj] = "uid-1"
        return "uid-1"

    def _list_parts(self, bucket, obj, upload_id):
        return types.SimpleNamespace(parts=[])

    def _upload_part(self, bucket, obj, data, length, upload_id, part_number):
        if self.fail_on == part_number:
            self.fail_on = None
            raise RuntimeError("simulated disconnect")
        self.parts.setdefault(obj, {})[part_number] = "etag-%d" % part_number
        return "etag-%d" % part_number

    def _complete_multipart_upload(self, bucket, obj, upload_id, parts):
        self.completed = sorted(p.part_number for p in parts)


def _storage_with(fake):
    st = MinioStorage.__new__(MinioStorage)
    st._client = fake
    return st


def test_resumable_upload_resumes_after_interrupt(tmp_path: Path):
    src = tmp_path / "blob.bin"
    src.write_bytes(b"x" * (12 * 1024 * 1024))
    state = tmp_path / "blob.bin.part.upload.json"

    fake = _FakeClient()
    st = _storage_with(fake)
    fake.fail_on = 2
    try:
        st.upload_resumable("b", "k/blob.bin", src, state, part_size=5 * 1024 * 1024)
        raise AssertionError("expected interrupt")
    except RuntimeError:
        pass
    assert state.is_file()
    assert fake.parts["k/blob.bin"] == {1: "etag-1"}

    # 第二次：从已有分片继续，不重传 part1
    st.upload_resumable("b", "k/blob.bin", src, state, part_size=5 * 1024 * 1024)
    assert fake.completed == [1, 2, 3]
    assert not state.exists()


def test_small_file_falls_back(tmp_path: Path):
    src = tmp_path / "small.bin"
    src.write_bytes(b"abc")
    fake = _FakeClient()
    st = _storage_with(fake)
    st.upload = lambda bucket, obj, path: "s3://b/k"  # type: ignore[method-assign]
    assert st.upload_resumable("b", "k", src, tmp_path / "s.json", part_size=1024) == "s3://b/k"
