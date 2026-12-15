"""执行器 dry-run 测试。"""

from image_builder.executor import BuildExecutor


def test_dry_run(tmp_path):
    events = []
    ex = BuildExecutor("dry-run", tmp_path)
    spec = {"metadata": {"name": "demo"}, "baseImage": "busybox",
            "build": {"mode": "structured", "systemPackages": ["curl"]}}
    image = ex.build("123", spec, lambda t, p: events.append((t, p)))
    assert image["repository"].endswith("private/local/demo:v0.0.0")
    assert image["digest"].startswith("sha256:")
    assert any(t == "result" for t, _ in events) is False
    assert events[0][0] == "progress" and events[0][1]["phase"] == "prepare"


def test_security_sbom_trivy_fallback_and_sign(tmp_path, monkeypatch):
    """syft 缺失时回退 trivy SBOM；开启扫描/签名后产物键齐备。"""
    calls = []

    def fake_run(self, cmd, emit, name):
        calls.append(name)
        if name == "sbom":  # syft 缺失
            return None
        if name == "sbom-trivy":
            return {"bomFormat": "CycloneDX"}
        if name == "scan":
            return {"Results": [{"Target": "x"}]}
        if name == "cosign":
            return "signed"
        return None

    monkeypatch.setattr(BuildExecutor, "_run_tool", fake_run)
    ex = BuildExecutor("dry-run", tmp_path, scan=True, sbom=True, sign=True,
                       cosign_key="/keys/cosign.key", cosign_insecure=True)
    image = {"repository": "reg/maas/demo", "digest": "sha256:" + "a" * 64}
    out = ex._with_security(image, lambda t, p: None)
    assert out["sbom"] == {"bomFormat": "CycloneDX"}
    assert out["scan"] == {"Results": [{"Target": "x"}]}
    assert out["signature"] == "reg/maas/demo@sha256:" + "a" * 64
    assert calls == ["sbom", "sbom-trivy", "scan", "cosign"]


def test_registry_helpers(tmp_path):
    """仓库判定/标签拆分/鉴权头/digest 提取。"""
    import base64, json
    ex = BuildExecutor("dry-run", tmp_path)
    assert ex._has_registry("registry.example.com:15000/maas/demo:v1")
    assert ex._has_registry("localhost/maas/demo")
    assert not ex._has_registry("maas/demo:v1")
    assert ex._split_tag("reg/maas/demo:v1") == ("reg/maas/demo", "v1")
    assert ex._split_tag("reg/maas/demo") == ("reg/maas/demo", "latest")
    assert json.loads(base64.urlsafe_b64decode(ex._registry_auth("reg"))) == {}
    ex2 = BuildExecutor("dry-run", tmp_path, registry_user="u", registry_password="p")
    auth = json.loads(base64.urlsafe_b64decode(ex2._registry_auth("reg")))
    assert auth == {"username": "u", "password": "p", "serveraddress": "reg"}
    assert ex._digest_from_inspect({"RepoDigests": ["reg/maas/demo@sha256:abc"]}) == "sha256:abc"
    assert ex._digest_from_inspect({}) is None


def test_digest_from_inspect_prefers_target_repo(tmp_path):
    """多个 RepoDigests 时优先匹配目标仓库，避免取到 base 镜像摘要。"""
    ex = BuildExecutor("docker-api", tmp_path)
    info = {"RepoDigests": [
        "registry.example.com:15000/public/engine/ollama@sha256:" + "1" * 64,
        "registry.example.com:15000/private/0/app:v0.0.0@sha256:" + "2" * 64,
    ]}
    assert ex._digest_from_inspect(info, "registry.example.com:15000/private/0/app:v0.0.0") == "sha256:" + "2" * 64
    # 无匹配时返回 None（不误取他仓 digest）
    assert ex._digest_from_inspect(
        {"RepoDigests": ["reg/a@sha256:" + "3" * 64]}, "reg/b:latest") is None
    # 未提供仓库时回退首个
    assert ex._digest_from_inspect({"RepoDigests": ["reg/a@sha256:" + "3" * 64]}) == "sha256:" + "3" * 64
    assert ex._digest_from_inspect({"RepoDigests": []}, "reg/b:latest") is None


def test_resolve_pushed_digest_no_registry(tmp_path):
    ex = BuildExecutor("docker-api", tmp_path, registry_url="")
    assert ex._resolve_pushed_digest("private/0/app:v1") is None
