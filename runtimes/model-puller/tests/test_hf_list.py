"""HF 列文件：hub 库失败时回退 HTTP tree API（含分页）。"""

import asyncio
import types


from model_puller.pullers.huggingface import HuggingFaceSource


def _source():
    return HuggingFaceSource("https://hf-mirror.com", None, 1024, 1, 0.01, 1.0, 1.0)


def test_list_files_falls_back_to_http(monkeypatch):
    src = _source()
    # hub 库始终失败
    monkeypatch.setattr(src, "_list_sync", lambda *a, **k: (_ for _ in ()).throw(ValueError("Expecting value: line 1 column 1 (char 0)")))

    class _Resp:
        def __init__(self, payload, link=None):
            self.status_code = 200
            self._payload = payload
            self.headers = {"link": link} if link else {}

        def json(self):
            return self._payload

    class _Client:
        def __init__(self):
            self.calls = 0

        async def get(self, url, headers=None):
            self.calls += 1
            if self.calls == 1:
                return _Resp([{"type": "file", "path": "a.safetensors", "size": 10,
                               "lfs": {"sha256": "aa"}}],
                             '<https://hf-mirror.com/api/models/o/m/tree/main?recursive=true&cursor=2>; rel="next"')
            return _Resp([{"type": "file", "path": "b.safetensors", "size": 20}])

    src._client = _Client()
    files = asyncio.run(src.list_files("o/m", "main"))
    assert [f.path for f in files] == ["a.safetensors", "b.safetensors"]
    assert files[0].is_lfs and files[0].sha256 == "aa"
    assert files[1].size == 20
