"""Dockerfile 渲染：本地引用补全 registry 主机。"""

from image_builder.dockerfile import render_dockerfile


def test_local_ref_qualified():
    spec = {"spec": {"baseImage": "public/base/os/busybox:1.36", "build": {"mode": "structured"}}}
    df = render_dockerfile(spec, "/tmp", registry_url="registry.example.com:15000")
    assert df.splitlines()[0] == "FROM registry.example.com:15000/public/base/os/busybox:1.36"


def test_remote_ref_unchanged():
    spec = {"spec": {"baseImage": "docker.io/library/alpine:3.20", "build": {"mode": "structured"}}}
    df = render_dockerfile(spec, "/tmp", registry_url="registry.example.com:15000")
    assert df.splitlines()[0] == "FROM docker.io/library/alpine:3.20"


def test_base_digest_dedup():
    """baseImage 自带 @digest 且 baseImageDigest 同时存在时，只保留一个 @digest。"""
    spec = {"spec": {"baseImage": "public/base/os/busybox:1.36@sha256:" + "a" * 64,
                     "baseImageDigest": "sha256:" + "b" * 64, "build": {"mode": "structured"}}}
    df = render_dockerfile(spec, "/tmp", registry_url="registry.example.com:15000")
    assert df.splitlines()[0] == "FROM registry.example.com:15000/public/base/os/busybox:1.36@sha256:" + "b" * 64
    assert df.count("@sha256:") == 1


def test_base_inline_digest_kept_when_no_field():
    spec = {"spec": {"baseImage": "public/base/os/busybox:1.36@sha256:" + "a" * 64,
                     "build": {"mode": "structured"}}}
    df = render_dockerfile(spec, "/tmp", registry_url="registry.example.com:15000")
    assert df.splitlines()[0] == "FROM registry.example.com:15000/public/base/os/busybox:1.36@sha256:" + "a" * 64


# ---- baseImageOrigin 决策（P1/P2） ----

from image_builder.dockerfile import _resolve_base, _qualify_dockerfile  # noqa: E402


def test_resolve_base_local_injects_registry():
    spec = {"baseImage": "public/base/os/ubuntu:22.04", "baseImageOrigin": "local"}
    assert _resolve_base(spec, "http://registry.example.com:15000") == "registry.example.com:15000/public/base/os/ubuntu:22.04"


def test_resolve_base_local_strips_existing_host():
    spec = {"baseImage": "old.host/public/base/os/ubuntu:22.04", "baseImageOrigin": "local"}
    assert _resolve_base(spec, "http://reg:5000") == "reg:5000/public/base/os/ubuntu:22.04"


def test_resolve_base_public_keeps_ref_or_registry():
    assert _resolve_base({"baseImage": "nvcr.io/nvidia/l4t:r35", "baseImageOrigin": "public"}, "reg") == "nvcr.io/nvidia/l4t:r35"
    assert _resolve_base({"baseImage": "python:3.12-slim", "baseImageOrigin": "public", "baseImageRegistry": "nvcr.io"}, "reg") == "nvcr.io/python:3.12-slim"


def test_resolve_base_public_mirror_rewrites_dockerio(monkeypatch):
    monkeypatch.setenv("MAAS_PUBLIC_REGISTRY_MIRROR", "mirror.local:5000")
    assert _resolve_base({"baseImage": "docker.io/library/python:3.12-slim", "baseImageOrigin": "public"}, "reg") == "mirror.local:5000/library/python:3.12-slim"
    assert _resolve_base({"baseImage": "library/busybox", "baseImageOrigin": "public"}, "reg") == "mirror.local:5000/library/busybox"


def test_resolve_base_infer_origin():
    assert _resolve_base({"baseImage": "public/base/os/ubuntu:22.04"}, "reg:5000") == "reg:5000/public/base/os/ubuntu:22.04"
    assert _resolve_base({"baseImage": "docker.io/library/python:3.12-slim"}, "reg:5000") == "docker.io/library/python:3.12-slim"


def test_qualify_dockerfile_rewrites_from():
    spec = {"baseImage": "public/base/os/ubuntu:22.04", "baseImageOrigin": "local"}
    text = "FROM public/base/os/ubuntu:22.04\nRUN echo hi\n"
    out = _qualify_dockerfile(text, spec, "http://reg:5000")
    assert out.startswith("FROM reg:5000/public/base/os/ubuntu:22.04\n")
