"""健康服务：/healthz/live 与 /healthz/ready。"""

import json
import urllib.request

from maas_runtime.health import start_health_server


def _get(url):
    with urllib.request.urlopen(url, timeout=2) as resp:
        return resp.status, json.loads(resp.read().decode())


def _get_text(url):
    with urllib.request.urlopen(url, timeout=2) as resp:
        return resp.status, resp.read().decode()


def test_health_live_ready_and_not_ready():
    ready = {"ok": True}
    started = {"ok": True}
    srv = start_health_server(name="t", ready=lambda: ready["ok"], startup=lambda: started["ok"], port=0)
    # port=0 => disabled (returns None) 属于边界；改用显式高端口
    assert srv is None
    srv = start_health_server(name="t", ready=lambda: ready["ok"], startup=lambda: started["ok"],
                              port=18765)
    try:
        st, body = _get("http://127.0.0.1:18765/healthz/live")
        assert st == 200 and body["status"] == "live"
        st, body = _get("http://127.0.0.1:18765/healthz/ready")
        assert st == 200 and body["status"] == "ready"
        st, body = _get("http://127.0.0.1:18765/healthz/startup")
        assert st == 200 and body["status"] == "started"
        started["ok"] = False
        try:
            _get("http://127.0.0.1:18765/healthz/startup")
            raise AssertionError("expected 503")
        except urllib.error.HTTPError as ex:  # type: ignore[attr-defined]
            assert ex.code == 503
        st, text = _get_text("http://127.0.0.1:18765/metrics")
        assert st == 200 and "python_gc" in text
        started["ok"] = True
        ready["ok"] = False
        try:
            _get("http://127.0.0.1:18765/healthz/ready")
            raise AssertionError("expected 503")
        except urllib.error.HTTPError as ex:  # type: ignore[attr-defined]
            assert ex.code == 503
    finally:
        srv.shutdown()
