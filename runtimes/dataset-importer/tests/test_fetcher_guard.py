"""HF 端点兜底与 Xet 错误可读化。"""

import sys
import types

from dataset_importer.fetcher import HuggingFaceFetcher, RawHttpFetcher, _hf_endpoint


def test_hf_endpoint_guard():
    assert _hf_endpoint("") == "https://hf-mirror.com"
    assert _hf_endpoint("https://modelscope.cn") == "https://hf-mirror.com"
    assert _hf_endpoint("https://hf-mirror.com") == "https://hf-mirror.com"


def test_xet_error_is_friendly(tmp_path, monkeypatch):
    fake = types.ModuleType("huggingface_hub")

    def _boom(**kwargs):
        raise RuntimeError("CAS Client Error: error sending request for url (https://us.aws.cdn.hf.co/xorbs/x)")

    fake.snapshot_download = _boom
    monkeypatch.setitem(sys.modules, "huggingface_hub", fake)
    f = HuggingFaceFetcher("https://hf-mirror.com")
    try:
        f.snapshot("org/name", None, None, str(tmp_path))
        raise AssertionError("expected failure")
    except RuntimeError as ex:
        assert "禁用 Xet" in str(ex)


def test_manual_redirect_strips_auth_and_handles_range(tmp_path):
    """跨主机重定向去 Auth；307 保留 Range；302 转 GET 去 Range。"""
    import httpx

    seen = []

    def handler(request: httpx.Request) -> httpx.Response:
        host = request.url.host
        seen.append((host, request.headers.get("authorization"), request.headers.get("range")))
        if host == "hf-mirror.com" and request.url.path.endswith("a.bin"):
            return httpx.Response(307, headers={"location": "https://cas-bridge.xethub.hf.co/blob/a.bin"})
        if host == "cas-bridge.xethub.hf.co":
            return httpx.Response(200, content=b"DATA")
        return httpx.Response(404)

    f = RawHttpFetcher("https://hf-mirror.com", token="secret",
                       transport=httpx.MockTransport(handler))
    part = tmp_path / "a.bin.part"
    part.write_bytes(b"OLDDATA")  # 偏移>0，应携带 Range
    f._download("org/name", "main", "a.bin", 100, tmp_path / "a.bin")
    # 第一个请求带 Auth + Range；跨主机重定向后不带 Auth
    assert seen[0][0] == "hf-mirror.com" and seen[0][1] == "Bearer secret" and seen[0][2] == "bytes=7-"
    assert seen[1][0] == "cas-bridge.xethub.hf.co" and seen[1][1] is None


def test_302_converts_to_get_without_range(tmp_path):
    import httpx
    seen = []

    def handler(request: httpx.Request) -> httpx.Response:
        seen.append((request.method, request.headers.get("range")))
        if not request.url.path.endswith("/other"):
            return httpx.Response(302, headers={"location": "https://hf-mirror.com/other"})
        return httpx.Response(200, content=b"X")

    f = RawHttpFetcher("https://hf-mirror.com", transport=httpx.MockTransport(handler))
    f._download("org/n", "main", "a.bin", 1, tmp_path / "a.bin")
    assert seen[0] == ("GET", None)  # 初始无 Range（offset=0）
    assert all(m == "GET" for m, _ in seen)


def test_redirect_16_hops_allowed(tmp_path):
    """最多 16 跳（预留能力）：15 跳后到达目标应成功。"""
    import httpx

    def handler(request: httpx.Request) -> httpx.Response:
        seg = request.url.path.strip("/")
        n = int(seg) if seg.isdigit() else 0
        if n < 15:
            return httpx.Response(307, headers={"location": f"/{n + 1}"})
        return httpx.Response(200, content=b"OK")

    f = RawHttpFetcher("https://hf-mirror.com", max_redirects=16,
                       transport=httpx.MockTransport(handler))
    f._download("org/n", "main", "x.bin", 2, tmp_path / "x.bin")
    assert (tmp_path / "x.bin").read_bytes() == b"OK"


def test_redirect_loop_detected():
    import httpx

    def handler(request: httpx.Request) -> httpx.Response:
        return httpx.Response(307, headers={"location": request.url.path})

    f = RawHttpFetcher("https://hf-mirror.com", transport=httpx.MockTransport(handler))
    try:
        f._send("https://hf-mirror.com/loop")
        raise AssertionError("expected loop error")
    except RuntimeError as ex:
        assert "loop" in str(ex)


def test_short_url_strips_query():
    from dataset_importer.fetcher import _short_url
    out = _short_url("https://hf-mirror.com/api/x?Signature=abc&Policy=zzz")
    assert out == "hf-mirror.com/api/x"


def test_download_429_retry_after(tmp_path):
    """429 限流：按 Retry-After 退避后重试成功。"""
    import httpx

    calls = {"n": 0}

    def handler(request: httpx.Request) -> httpx.Response:
        calls["n"] += 1
        if calls["n"] == 1:
            return httpx.Response(429, headers={"retry-after": "1"})
        return httpx.Response(200, content=b"OK")

    f = RawHttpFetcher("https://hf-mirror.com", max_retries=3, backoff=0.01,
                       transport=httpx.MockTransport(handler))
    f._download("org/n", "main", "x.bin", 2, tmp_path / "x.bin")
    assert (tmp_path / "x.bin").read_bytes() == b"OK"
    assert calls["n"] == 2


def test_retry_after_parsing():
    import httpx
    from dataset_importer.fetcher import _retry_after
    assert _retry_after(httpx.Response(429, headers={"retry-after": "3"}), 1.0) == 3.0
    assert _retry_after(httpx.Response(429), 1.0) == 1.0
    assert _retry_after(httpx.Response(429, headers={"retry-after": "999"}), 2.0) == 60.0
