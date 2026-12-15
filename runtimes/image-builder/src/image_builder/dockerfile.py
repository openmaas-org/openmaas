"""ImageSpec → Dockerfile 渲染（structured 模式）。"""

from __future__ import annotations

import base64
import os
import re
from pathlib import Path
from typing import Any


#: pip 缓存挂载前缀（BuildKit）
_PIP_CACHE = "RUN --mount=type=cache,target=/root/.cache/pip,sharing=locked"


def render_dockerfile(spec: dict[str, Any], work_dir: str | Path, registry_url: str = "",
                      tz: str = "Asia/Shanghai") -> str:
    """按 ImageSpec 渲染 Dockerfile 文本。

    structured：由基础镜像 + 系统包 + 框架/依赖 + files + env/entrypoint + postBuild + healthcheck 生成；
    dockerfile：直通 inline 或 path 内容。
    """
    spec = spec.get("spec", spec)
    build = spec.get("build") or {}
    if build.get("mode") == "dockerfile":
        df = build.get("dockerfile") or {}
        if df.get("inline"):
            text = str(df["inline"]).rstrip() + "\n"
        else:
            path = df.get("path")
            if not path:
                raise ValueError("dockerfile 模式缺少 dockerfile.inline/path")
            text = Path(path).read_text(encoding="utf-8")
        return _qualify_dockerfile(text, spec, registry_url)

    lines: list[str] = []
    # BuildKit 语法：仅在显式指定前端镜像时写入（离线环境避免拉取 docker.io 前端；默认用内置前端）
    _frontend = os.environ.get("MAAS_DOCKERFILE_FRONTEND", "")
    if _frontend:
        lines.append(f"# syntax={_frontend}")
    base = _resolve_base(spec, registry_url)
    digest = spec.get("baseImageDigest")
    # baseImage 自带 @digest 与 baseImageDigest 去重，避免 FROM repo@d1@d2
    if "@" in base:
        base, inline_digest = base.split("@", 1)
        if not digest:
            digest = inline_digest
    lines.append(f"FROM {base}@{digest}" if digest else f"FROM {base}")
    # 时区唯一事实源（平台 MAAS_TZ）：禁用 apt 交互并固定 TZ，避免 tzdata 交互提示阻塞构建
    lines.append("ENV DEBIAN_FRONTEND=noninteractive")
    lines.append('ENV TZ="' + (tz or "Asia/Shanghai") + '"')
    if build.get("systemPackages"):
        pkgs = " ".join(build["systemPackages"])
        lines.append("RUN --mount=type=cache,target=/var/cache/apt,sharing=locked "
                     "--mount=type=cache,target=/var/lib/apt/lists,sharing=locked "
                     f"apt-get update && apt-get install -y --no-install-recommends {pkgs}")
    python = build.get("python") or {}
    default_manager = python.get("packageManager") or "pip"
    channels = python.get("channels") or []
    if python.get("requirements"):
        req = " ".join(python["requirements"])
        if default_manager == "conda":
            lines.append(f"RUN conda install -y {_conda_channels(channels)} {req}")
        else:
            lines.append(f"{_PIP_CACHE} pip install {req}")
    for fw in build.get("frameworks") or []:
        lines.append(_framework_line(fw, default_manager, channels, python.get("indexUrl")))
    for pkg in build.get("pip") or []:
        if pkg.get("version"):
            lines.append(f"{_PIP_CACHE} pip install {pkg['name']}=={pkg['version']}")
        else:
            lines.append(f"{_PIP_CACHE} pip install {pkg['name']}")
    for f in build.get("files") or []:
        lines.extend(_file_lines(f))
    for k, v in (build.get("env") or {}).items():
        lines.append(f'ENV {k}="{v}"')
    for pb in list(build.get("postBuild") or []) + list(spec.get("postBuild") or []):
        if pb.get("shell"):
            lines.append(f"RUN {pb['shell']}")
        elif pb.get("command"):
            lines.append("RUN " + " ".join(str(c) for c in pb["command"]))
    hc = spec.get("healthcheck")
    if hc and hc.get("test"):
        lines.append(_healthcheck_line(hc))
    if build.get("entrypoint"):
        lines.append("ENTRYPOINT " + _json_array(build["entrypoint"]))
    if build.get("cmd"):
        lines.append("CMD " + _json_array(build["cmd"]))
    return "\n".join(lines) + "\n"


def _framework_line(fw: dict[str, Any], default_manager: str, channels: list[str],
                    index_url: str | None) -> str:
    name = fw["name"]
    version = fw.get("version")
    method = fw.get("method") or default_manager
    options = fw.get("installOptions") or ""
    if method == "conda":
        spec = f"{name}={version}" if version else name
        return f"RUN conda install -y {_conda_channels(channels)} {spec}"
    spec = f"{name}=={version}" if version else name
    source = fw.get("source") or index_url
    src = f" --index-url {source}" if source else ""
    extra = f" {options}" if options else ""
    return f"{_PIP_CACHE} pip install{src} {spec}{extra}"


def _conda_channels(channels: list[str]) -> str:
    return " ".join(f"-c {c}" for c in channels) if channels else "-c conda-forge"


def _file_lines(f: dict[str, Any]) -> list[str]:
    dest = f["dest"]
    out: list[str] = []
    if f.get("content") is not None:
        encoded = base64.b64encode(str(f["content"]).encode("utf-8")).decode("ascii")
        parent = str(Path(dest).parent)
        mkdir = f"RUN mkdir -p {parent} && " if parent not in ("", "/", ".") else ""
        out.append(f"{mkdir}printf '%s' '{encoded}' | base64 -d > {dest}")
    else:
        out.append(f"COPY {f['source']} {dest}")
    if f.get("mode"):
        out.append(f"RUN chmod {f['mode']} {dest}")
    return out


def _healthcheck_line(hc: dict[str, Any]) -> str:
    opts = ""
    if hc.get("interval"):
        opts += f" --interval={hc['interval']}"
    if hc.get("timeout"):
        opts += f" --timeout={hc['timeout']}"
    if hc.get("startPeriod"):
        opts += f" --start-period={hc['startPeriod']}"
    if hc.get("retries") is not None:
        opts += f" --retries={hc['retries']}"
    test = list(hc["test"])
    first = str(test[0]) if test else ""
    if first == "CMD-SHELL":
        cmd = " ".join(str(x) for x in test[1:])
        return f"HEALTHCHECK{opts} CMD {cmd}"
    if first == "NONE":
        return "HEALTHCHECK NONE"
    if first == "CMD":
        return "HEALTHCHECK" + opts + " CMD " + _json_array([str(x) for x in test[1:]])
    return "HEALTHCHECK" + opts + " CMD " + _json_array([str(x) for x in test])


def _json_array(items: list[str]) -> str:
    body = ", ".join('"' + str(i).replace('"', '\\"') + '"' for i in items)
    return f"[{body}]"


def _host_of(url: str) -> str:
    return (url or "").replace("http://", "").replace("https://", "").rstrip("/")


def _has_registry_host(ref: str) -> bool:
    """是否显式带 registry host（需含 '/'，且首段为 host）。"""
    if "/" not in ref:
        return False
    first = ref.split("/", 1)[0]
    return "." in first or ":" in first or first == "localhost"


def _looks_fully_qualified(ref: str) -> bool:
    """启发式：是否像已限定引用（无 '/' 时含 . 或 : 视为已限定；有 '/' 时首段为 host）。"""
    if "/" not in ref:
        return "." in ref or ":" in ref
    first = ref.split("/", 1)[0]
    return "." in first or ":" in first or first == "localhost"


def _infer_origin(ref: str) -> str:
    """未声明 baseImageOrigin 时的启发式推断（保持历史行为）。"""
    if _looks_fully_qualified(ref):
        return "public"
    if ref.startswith("public/") or ref.startswith("maas/"):
        return "local"
    return "local"


def _resolve_base(spec: dict[str, Any], registry_url: str) -> str:
    """按 baseImageOrigin 决策基础镜像引用。

    - local：注入运行时 registry host（spec 不写 host）；
    - public：保持原引用（无 host 默认 docker.io），可用 baseImageRegistry 或平台 mirror 改写。
    """
    base = spec.get("baseImage", "") or ""
    if not base:
        return base
    origin = (spec.get("baseImageOrigin") or "").strip() or _infer_origin(base)
    registry = (spec.get("baseImageRegistry") or "").strip()
    mirror = _host_of(os.environ.get("MAAS_PUBLIC_REGISTRY_MIRROR", ""))
    if origin == "public":
        if _has_registry_host(base):
            host, _, rest = base.partition("/")
            if mirror and host in ("docker.io", "index.docker.io", "registry-1.docker.io"):
                return f"{mirror}/{rest}"
            return base
        prefix = registry or mirror
        return f"{prefix}/{base}" if prefix else base
    # local：忽略/剥离任何 host，统一注入运行时 host
    if _has_registry_host(base):
        base = base.split("/", 1)[1]
    host = _host_of(registry_url)
    return f"{host}/{base}" if host else base


def _qualify_dockerfile(text: str, spec: dict[str, Any], registry_url: str) -> str:
    """dockerfile 模式：将 `FROM <baseImage>` 按 origin 决策改写（与 structured 统一）。"""
    base = spec.get("baseImage", "") or ""
    if not base:
        return text
    resolved = _resolve_base(spec, registry_url)
    if resolved == base:
        return text
    pattern = re.compile(r"(?im)^(\s*FROM\s+)" + re.escape(base) + r"(?=\s|@|$)")
    return pattern.sub(lambda m: m.group(1) + resolved, text)
