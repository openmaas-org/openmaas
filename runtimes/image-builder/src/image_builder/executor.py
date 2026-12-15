"""镜像构建执行器：dry-run / buildctl / docker / docker-api。

P5.0：回传真实镜像 digest/size/platforms，并支持推送本地仓库。
"""

from __future__ import annotations

import base64
import hashlib
import http.client
import io
import json
import socket
import subprocess
import tarfile
import time
import urllib.parse
from pathlib import Path
from typing import Any, Callable, Optional

from image_builder.dockerfile import render_dockerfile

Event = Callable[[str, dict], None]


class BuildExecutor:
    """执行一次构建；通过 emit(type, event) 上报 build-event。"""

    def __init__(self, backend: str, work_dir: str | Path, registry_url: str = "",
                 scan: bool = False, sbom: bool = False, sign: bool = False,
                 cache_ref: str = "", offline: bool = False, cosign_key: str = "",
                 cosign_insecure: bool = False, registry_user: str = "",
                 registry_password: str = "", push: bool = True, tz: str = "Asia/Shanghai") -> None:
        self.backend = backend
        self.work_dir = Path(work_dir)
        self.registry_url = registry_url
        self.scan = scan
        self.sbom = sbom
        self.sign = sign
        self.cache_ref = cache_ref
        self.offline = offline
        self.cosign_key = cosign_key
        self.cosign_insecure = cosign_insecure
        self.registry_user = registry_user
        self.registry_password = registry_password
        self.push = push
        self.tz = tz or "Asia/Shanghai"
        self._current_spec: dict[str, Any] = {}

    def build(self, build_id: str, spec: dict[str, Any], emit: Event) -> dict[str, Any]:
        """执行构建并返回 image 产物信息。"""
        self.work_dir.mkdir(parents=True, exist_ok=True)
        emit("progress", {"phase": "prepare", "percent": 10})
        dockerfile = render_dockerfile(spec, self.work_dir, self.registry_url, self.tz)
        dockerfile_path = self.work_dir / f"{build_id}.Dockerfile"
        dockerfile_path.write_text(dockerfile, encoding="utf-8")
        emit("log", {"level": "INFO", "message": f"Dockerfile written: {dockerfile_path}"})
        emit("dockerfile", {"content": dockerfile})
        if self.offline:
            emit("log", {"level": "INFO", "message": "offline mode: 使用本地/预导入镜像"})

        self._current_spec = spec
        repository = self._repository(spec)
        platforms = self._platforms(spec)
        # 多架构（platforms>1）：必须走 buildctl（BuildKit），否则显式报错，避免“声明>现实”
        if len(platforms) > 1 and self.backend in ("dry-run", "docker-api", "docker"):
            emit("log", {"level": "INFO", "message": f"multi-arch requested {platforms}; switch to buildctl backend"})
            self.backend = "buildctl"
        if self.backend == "dry-run":
            return self._dry_run(build_id, dockerfile, repository, emit)
        if self.backend == "buildctl":
            return self._with_security(self._buildctl(build_id, dockerfile_path, repository, emit), emit)
        if self.backend == "docker-api":
            return self._with_security(self._docker_api(build_id, dockerfile_path, repository, spec, emit), emit)
        if self.backend == "docker":
            return self._with_security(self._docker_cli(build_id, dockerfile_path, repository, emit), emit)
        raise ValueError(f"unknown backend: {self.backend}")

    # ---------- 后端实现 ----------

    def _buildctl(self, build_id: str, dockerfile_path: Path, repository: str, emit: Event) -> dict[str, Any]:
        """BuildKit（buildctl）构建并推送；digest 取自 metadata-file；支持多平台。"""
        meta_path = self.work_dir / f"{build_id}.meta.json"
        platforms = self._platforms(self._current_spec)
        cmd = ["buildctl", "build", "--progress=plain", "--frontend=dockerfile.v0",
               "--local", f"context={self.work_dir}",
               "--local", f"dockerfile={self.work_dir}",
               "--opt", f"filename={dockerfile_path.name}"]
        if platforms:
            cmd += ["--opt", "platform=" + ",".join(platforms)]
        if self.cache_ref:
            cmd += ["--export-cache", f"type=registry,ref={self.cache_ref}",
                    "--import-cache", f"type=registry,ref={self.cache_ref}"]
        cmd += ["--metadata-file", str(meta_path),
                "--output", f"type=image,name={repository},push=true"]
        self._run_cli(cmd, emit)
        result = {"repository": repository, "digest": None, "sizeBytes": None, "platforms": []}
        if meta_path.is_file():
            try:
                meta = json.loads(meta_path.read_text(encoding="utf-8"))
                result["digest"] = meta.get("containerimage.digest")
                result["platforms"] = [meta.get("containerimage.platforms")] if meta.get(
                    "containerimage.platforms") else []
            except Exception as ex:  # noqa: BLE001
                emit("log", {"level": "WARN", "message": f"metadata parse failed: {ex}"})
        resolved = self._resolve_pushed_digest(repository)
        if resolved:
            result["digest"] = resolved
        if not result["digest"]:
            emit("log", {"level": "WARN", "message": "no digest in buildctl metadata"})
        if not result["platforms"]:
            result["platforms"] = platforms
        result["pushed"] = True
        emit("progress", {"phase": "push", "percent": 90})
        return result

    def _docker_cli(self, build_id: str, dockerfile_path: Path, repository: str, emit: Event) -> dict[str, Any]:
        """docker CLI 构建 + 可选推送。"""
        cmd = ["docker", "build", "--progress=plain", "-f", str(dockerfile_path), "-t", repository]
        if self.cache_ref:
            cmd += ["--cache-from", self.cache_ref]
        cmd.append(str(self.work_dir))
        self._run_cli(cmd, emit)
        return self._finalize_local_image(repository, emit)

    def _docker_api(self, build_id: str, dockerfile_path: Path, repository: str,
                    spec: dict[str, Any], emit: Event) -> dict[str, Any]:
        """通过 Docker Engine API（unix socket）构建，无需 docker CLI。"""
        emit("progress", {"phase": "build", "percent": 40})
        buf = io.BytesIO()
        with tarfile.open(fileobj=buf, mode="w") as tar:
            data = dockerfile_path.read_text(encoding="utf-8").encode("utf-8")
            info = tarfile.TarInfo("Dockerfile")
            info.size = len(data)
            tar.addfile(info, io.BytesIO(data))
        buf.seek(0)
        conn = self._docker_conn()
        try:
            conn.request("POST", f"/v1.43/build?t={repository}&dockerfile=Dockerfile",
                         body=buf.read(), headers={"Content-Type": "application/x-tar"})
            resp = conn.getresponse()
            for raw in resp:
                line = raw.decode("utf-8", errors="ignore").strip()
                if not line:
                    continue
                try:
                    obj = json.loads(line)
                except json.JSONDecodeError:
                    continue
                if obj.get("stream"):
                    emit("log", {"level": "INFO", "message": obj["stream"].strip()})
                if obj.get("error"):
                    raise RuntimeError(obj["error"].strip())
        finally:
            conn.close()
        return self._finalize_local_image(repository, emit)

    def _finalize_local_image(self, repository: str, emit: Event) -> dict[str, Any]:
        """推送（可选）并回传真实 digest/size/platforms；推送失败即报错。"""
        emit("progress", {"phase": "push", "percent": 90})
        pushed = False
        if self.push and self._has_registry(repository):
            name, tag = self._split_tag(repository)
            emit("log", {"level": "INFO", "message": f"pushing {name}:{tag}"})
            self._docker_push(name, tag)
            pushed = True
        info = self._docker_inspect(repository)
        # 需要本地 registry 可寻址的 manifest digest：优先 push 后 HEAD 权威解析；
        # 其次按目标仓库匹配 RepoDigests；绝不回退到 config Id（不可寻址）。
        digest = self._resolve_pushed_digest(repository) if pushed else None
        if not digest:
            digest = self._digest_from_inspect(info, repository)
        if not digest:
            emit("log", {"level": "WARN",
                         "message": "no registry manifest digest resolved; artifact digest left empty"})
        if self.push and not pushed:
            emit("log", {"level": "WARN", "message": "push skipped: repository has no registry host"})
        return {
            "repository": self._strip_host(repository),
            "digest": digest,
            "sizeBytes": info.get("Size"),
            "platforms": [f"{info.get('Os', '')}/{info.get('Architecture', '')}"] if info.get("Os") else [],
            "pushed": pushed,
        }

    # ---------- Docker Engine API ----------

    def _docker_conn(self) -> http.client.HTTPConnection:
        conn = http.client.HTTPConnection("localhost")
        conn.sock = socket.socket(socket.AF_UNIX, socket.SOCK_STREAM)
        conn.sock.connect("/var/run/docker.sock")
        return conn

    def _docker_inspect(self, reference: str) -> dict[str, Any]:
        conn = self._docker_conn()
        try:
            conn.request("GET", f"/v1.43/images/{urllib.parse.quote(reference, safe='/:@')}/json")
            resp = conn.getresponse()
            body = resp.read()
            if resp.status >= 400:
                raise RuntimeError(f"inspect failed {resp.status}: {body[:200]!r}")
            return json.loads(body)
        finally:
            conn.close()

    def _docker_push(self, name: str, tag: str) -> None:
        server = name.split("/")[0]
        conn = self._docker_conn()
        try:
            conn.request("POST", f"/v1.43/images/{urllib.parse.quote(name, safe='/:@')}/push?tag={tag}",
                         headers={"X-Registry-Auth": self._registry_auth(server)})
            resp = conn.getresponse()
            for raw in resp:
                line = raw.decode("utf-8", errors="ignore").strip()
                if not line:
                    continue
                try:
                    obj = json.loads(line)
                except json.JSONDecodeError:
                    continue
                if obj.get("error"):
                    raise RuntimeError(f"push failed: {obj['error']}")
        finally:
            conn.close()

    def _registry_auth(self, server: str) -> str:
        """Docker X-Registry-Auth（base64url JSON）。"""
        if not self.registry_user and not self.registry_password:
            payload: dict[str, str] = {}
        else:
            payload = {"username": self.registry_user, "password": self.registry_password,
                       "serveraddress": server}
        return base64.urlsafe_b64encode(json.dumps(payload).encode()).decode()

    def _has_registry(self, repository: str) -> bool:
        """仓库是否带 registry 主机（首段含 . 或 : 或为 localhost）。"""
        first = repository.split("/")[0]
        return "." in first or ":" in first or first == "localhost"

    def _qualify_repo(self, repository: str) -> str:
        """本地规范化引用补全 registry 主机（首段无 . / : / localhost 时）。"""
        if self._has_registry(repository) or not self.registry_url:
            return repository
        return self.registry_url.replace("http://", "").replace("https://", "").rstrip("/") + "/" + repository

    def _strip_host(self, repository: str) -> str:
        """去掉 registry 主机前缀，返回对外仓库名。"""
        if self._has_registry(repository):
            return repository.split("/", 1)[1]
        return repository



    def _split_tag(self, repository: str) -> tuple[str, str]:
        """拆分 name/tag（无 tag 默认 latest）。"""
        slash = repository.rfind("/")
        colon = repository.rfind(":")
        if colon > slash:
            return repository[:colon], repository[colon + 1:]
        return repository, "latest"

    def _digest_from_inspect(self, info: dict[str, Any], repository: str = "") -> Optional[str]:
        """从 RepoDigests 提取 registry 侧 manifest digest（仅按目标仓库匹配）。"""
        repo_digests = info.get("RepoDigests") or []
        digests = [rd.split("@", 1)[1] for rd in repo_digests if "@" in rd]
        if not digests:
            return None
        if not repository:
            return digests[0]
        name, _ = self._split_tag(repository)
        target = name.split("/", 1)[-1]
        for rd in repo_digests:
            if "@" not in rd:
                continue
            rd_name, _ = self._split_tag(rd.split("@", 1)[0])
            repo_part = rd_name.split("/", 1)[-1]
            if repo_part == target or repo_part.endswith("/" + target) or target.endswith(repo_part):
                return rd.split("@", 1)[1]
        # 未匹配目标仓库：宁可为空，也不误取他仓（可能是 FROM 的 base 镜像）摘要
        return None

    def _resolve_pushed_digest(self, repository: str) -> Optional[str]:
        """推送后向 registry 查询 tag 的 manifest digest（权威，兼容 index/manifest 差异）。"""
        if not self._has_registry(repository) or not self.registry_url:
            return None
        name, tag = self._split_tag(repository)
        # repository 可能自带 registry 主机前缀，仅在首段含 . / : / localhost 时剥离
        first = name.split("/", 1)[0]
        if "." in first or ":" in first or first == "localhost":
            repo = name.split("/", 1)[1]
        else:
            repo = name
        url = self.registry_url if "://" in self.registry_url else "http://" + self.registry_url
        parsed = urllib.parse.urlparse(url)
        host = parsed.hostname
        port = parsed.port or (443 if parsed.scheme == "https" else 80)
        accept = ("application/vnd.oci.image.index.v1+json,"
                  "application/vnd.docker.distribution.manifest.list.v2+json,"
                  "application/vnd.oci.image.manifest.v1+json,"
                  "application/vnd.docker.distribution.manifest.v2+json")
        headers = {"Accept": accept}
        if self.registry_user or self.registry_password:
            token = base64.b64encode(f"{self.registry_user}:{self.registry_password}".encode()).decode()
            headers["Authorization"] = f"Basic {token}"
        conn = http.client.HTTPConnection(host, port, timeout=20)
        try:
            conn.request("HEAD", f"/v2/{repo}/manifests/{tag}", headers=headers)
            resp = conn.getresponse()
            if resp.status >= 400:
                return None
            return resp.getheader("Docker-Content-Digest")
        except Exception:  # noqa: BLE001
            return None
        finally:
            conn.close()

    # ---------- 通用 ----------

    def _platforms(self, spec: dict[str, Any]) -> list[str]:
        """从 spec.platforms 读取平台列表（缺省空=宿主架构）。"""
        if not spec:
            return []
        inner = spec.get("spec", spec)
        pl = inner.get("platforms") or []
        return [str(p).strip() for p in pl if str(p).strip()]

    def _repository(self, spec: dict[str, Any]) -> str:
        metadata = (spec.get("metadata") or {})
        spec = spec.get("spec", spec)
        output = spec.get("output") or {}
        if output.get("repository"):
            tag = output.get("tag") or "latest"
            return self._qualify_repo(f"{output['repository']}:{tag}")
        name = metadata.get("name", "image")
        suffix = (self.registry_url.rstrip("/") + "/") if self.registry_url else ""
        return f"{suffix}private/local/{name}:v0.0.0"

    def _with_security(self, image: dict[str, Any], emit: Event) -> dict[str, Any]:
        """可选安全步骤：SBOM/扫描/签名（工具缺失则跳过）。

        SBOM 优先 syft，缺失时回退 trivy CycloneDX；扫描用 trivy；
        签名用 cosign（支持 --key，离线用 MAAS_BUILDER_COSIGN_KEY）。
        """
        repository = image.get("repository")
        detail = f"{repository}@{image.get('digest')}"
        if self.sbom:
            sbom = self._run_tool(["syft", detail, "-o", "cyclonedx-json"], emit, "sbom")
            if sbom is None:
                sbom = self._run_tool(
                    ["trivy", "image", "--format", "cyclonedx", "--scanners", "license",
                     "--insecure", detail], emit, "sbom-trivy")
            if sbom is not None:
                image["sbom"] = sbom
        if self.scan:
            scan = self._run_tool(
                ["trivy", "image", "--format", "json", "--insecure", detail], emit, "scan")
            if scan is not None:
                image["scan"] = scan
        if self.sign:
            cmd = ["cosign", "sign", "--yes"]
            if self.cosign_key:
                # cosign v3：key 签名需关闭 signing-config 与透明日志
                cmd += ["--use-signing-config=false", "--tlog-upload=false",
                        "--key", self.cosign_key]
            if self.cosign_insecure:
                cmd.append("--allow-insecure-registry")
            cmd.append(detail)
            if self._run_tool(cmd, emit, "cosign") is not None:
                image["signature"] = detail
        return image

    def _run_tool(self, cmd: list[str], emit: Event, name: str) -> Any:
        """运行安全工具；不存在或失败则返回 None。"""
        try:
            proc = subprocess.run(cmd, capture_output=True, text=True, timeout=600)
            if proc.returncode != 0:
                emit("log", {"level": "WARN", "message": f"{name} failed: {proc.stderr[:200]}"})
                return None
            emit("log", {"level": "INFO", "message": f"{name} done"})
            text = proc.stdout.strip()
            if not text:
                return True
            try:
                return json.loads(text)
            except json.JSONDecodeError:
                return text
        except FileNotFoundError:
            emit("log", {"level": "WARN", "message": f"{name} tool not found, skipped"})
            return None
        except Exception as ex:  # noqa: BLE001
            emit("log", {"level": "WARN", "message": f"{name} error: {ex}"})
            return None

    def _dry_run(self, build_id: str, dockerfile: str, repository: str, emit: Event) -> dict[str, Any]:
        for phase, pct in (("build", 40), ("scan", 70), ("push", 90)):
            emit("progress", {"phase": phase, "percent": pct})
            time.sleep(0.01)
        digest = "sha256:" + hashlib.sha256(dockerfile.encode("utf-8")).hexdigest()
        emit("log", {"level": "INFO", "message": f"dry-run built {repository}@{digest}"})
        return {"repository": repository, "digest": digest, "sizeBytes": len(dockerfile), "platforms": []}

    def _run_cli(self, cmd: list[str], emit: Event) -> None:
        emit("progress", {"phase": "build", "percent": 30})
        proc = subprocess.Popen(cmd, stdout=subprocess.PIPE, stderr=subprocess.STDOUT, text=True)
        assert proc.stdout is not None
        started = time.monotonic()
        pct = 30
        for line in proc.stdout:
            text = line.rstrip()
            if text:
                emit("log", {"level": "INFO", "message": text})
            # 无显式进度时，按时间自动推进（每 ~15s +2%，上限 85%），保证“只增不减”
            elapsed = time.monotonic() - started
            if pct < 85 and elapsed >= (pct - 30) / 2 * 15:
                pct = min(85, pct + 2)
                emit("progress", {"phase": "build", "percent": pct})
        code = proc.wait()
        if code != 0:
            raise RuntimeError(f"build failed exit={code}")
