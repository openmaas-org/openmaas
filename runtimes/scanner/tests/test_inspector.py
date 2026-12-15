"""scanner 运行时测试。"""

from scanner import inspector
from scanner.settings import ScannerSettings


def _settings():
    return ScannerSettings(image_url="http://svc", internal_token="tok", node_id="n1",
                           name="image-scanner", host="host", registry_url="reg")


def test_image_ref():
    assert inspector.image_ref("reg/maas/a", "sha256:x") == "reg/maas/a@sha256:x"
    assert inspector.image_ref("reg/maas/a", "v1") == "reg/maas/a:v1"


def test_full_repository():
    assert inspector.full_repository("maas/base/alpine", "registry.example.com:15000") == "registry.example.com:15000/maas/base/alpine"


def test_run_once(monkeypatch):
    calls = []

    def fake_request(url, token, method="GET", payload=None):
        calls.append((url, method, payload))
        if "/next" in url:
            return {"data": {"taskId": 9, "repository": "reg/maas/a", "reference": "sha256:x", "scanType": "full"}}
        return {}

    monkeypatch.setattr(inspector, "_request", fake_request)
    monkeypatch.setattr(inspector, "_is_cancelled", lambda *a, **k: False)
    monkeypatch.setattr(inspector, "_sbom", lambda ref, *a, **k: {"components": []})
    monkeypatch.setattr(inspector, "_trivy_json", lambda args, *a, **k: {"Results": []})

    assert inspector.run_once(_settings()) is True
    assert calls[-1][1] == "POST"
    assert calls[-1][2]["status"] == "succeeded"


def test_run_once_sbom_only(monkeypatch):
    calls = []

    def fake_request(url, token, method="GET", payload=None):
        calls.append((url, method, payload))
        if "/next" in url:
            return {"data": {"taskId": 10, "repository": "reg/maas/a", "reference": "sha256:x", "scanType": "sbom"}}
        return {}

    monkeypatch.setattr(inspector, "_request", fake_request)
    monkeypatch.setattr(inspector, "_is_cancelled", lambda *a, **k: False)
    monkeypatch.setattr(inspector, "_sbom", lambda ref, *a, **k: {"components": []})
    monkeypatch.setattr(inspector, "_trivy_json", lambda *a, **k: (_ for _ in ()).throw(AssertionError("sbom 不应调用 trivy")))

    assert inspector.run_once(_settings()) is True
    assert calls[-1][2]["scan"] is None
