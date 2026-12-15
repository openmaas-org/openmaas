"""镜像扫描 worker（scanner）：轮询待扫描任务，执行 syft/trivy 并回传构件/漏洞。"""

from __future__ import annotations

import json
import logging
import os
import shutil
import subprocess
import time
import urllib.error
import urllib.request
from typing import Any, Callable, Optional

from scanner.settings import ScannerSettings

LOGGER = logging.getLogger("scanner.inspector")

# syft 访问内网 HTTP registry
os.environ.setdefault("SYFT_REGISTRY_INSECURE_USE_HTTP", "true")

# 扫描子进程轮询取消/超时的间隔（秒）
_POLL_SECONDS = 5
# 单任务默认超时（秒），可经 MAAS_BUILDER_SCAN_TIMEOUT 覆盖
_SCAN_TIMEOUT = int(os.environ.get("MAAS_BUILDER_SCAN_TIMEOUT", "3600"))
# syft 并发（大镜像降低并发以减少内存）
_SYFT_PARALLELISM = os.environ.get("MAAS_BUILDER_SYFT_PARALLELISM", "1")


class Cancelled(Exception):
    """任务被取消。"""


def image_ref(repository: str, reference: str) -> str:
    """拼接镜像引用（digest 用 @，tag 用 :）。"""
    return f"{repository}@{reference}" if reference.startswith("sha256:") else f"{repository}:{reference}"


def full_repository(repository: str, registry_url: str) -> str:
    """补全 registry 主机（repository 无主机时）。"""
    first = repository.split("/")[0]
    if "." in first or ":" in first or first == "localhost":
        return repository
    host = registry_url.replace("http://", "").replace("https://", "").rstrip("/")
    return f"{host}/{repository}" if host else repository


def _request(url: str, token: str, method: str = "GET", payload: Optional[dict] = None) -> Any:
    """内部接口请求。"""
    data = json.dumps(payload).encode("utf-8") if payload is not None else None
    req = urllib.request.Request(url, data=data, method=method,
                                 headers={"Content-Type": "application/json", "X-Internal-Token": token})
    with urllib.request.urlopen(req, timeout=60) as resp:
        body = resp.read().decode("utf-8")
    return json.loads(body) if body else {}


def _is_cancelled(base: str, token: str, task_id: Any) -> bool:
    """轮询任务是否被取消（失败按未取消处理）。"""
    try:
        data = _request(f"{base}/internal/images/scans/{task_id}/status", token).get("data") or {}
        return bool(data.get("cancelled"))
    except Exception:  # noqa: BLE001
        return False


def _run(cmd: list[str], timeout: int, cancel: Optional[Callable[[], bool]] = None) -> str:
    """执行子进程：支持超时与取消（定期轮询），返回 stdout。"""
    proc = subprocess.Popen(cmd, stdout=subprocess.PIPE, stderr=subprocess.PIPE, text=True)
    start = time.time()
    while True:
        try:
            out, err = proc.communicate(timeout=_POLL_SECONDS)
        except subprocess.TimeoutExpired:
            if cancel is not None and cancel():
                proc.kill()
                proc.communicate()
                raise Cancelled()
            if time.time() - start > timeout:
                proc.kill()
                proc.communicate()
                raise RuntimeError(f"scan timeout >{timeout}s")
            continue
        if proc.returncode != 0:
            raise RuntimeError((err or "").strip()[:4000] or "scan failed")
        return out


def _trivy_json(args: list[str], cancel: Optional[Callable[[], bool]] = None,
                timeout: int = _SCAN_TIMEOUT) -> Any:
    """执行 trivy 并解析 stdout JSON；失败抛异常。"""
    out = _run(["trivy", *args], timeout, cancel)
    return json.loads(out) if out.strip() else None


def available_tools() -> str:
    """当前节点可用的扫描工具（逗号分隔）。"""
    return ",".join(name for name in ("trivy", "syft") if shutil.which(name))


def tool_versions() -> str:
    """扫描工具版本（启动日志用，best-effort）。"""
    out = []
    for name in ("trivy", "syft"):
        path = shutil.which(name)
        if not path:
            continue
        try:
            proc = subprocess.run([path, "--version"], capture_output=True, text=True, timeout=15)
            first = (proc.stdout or proc.stderr).strip().splitlines()[0] if (proc.stdout or proc.stderr).strip() else "?"
            out.append(f"{name}=({first})")
        except Exception:  # noqa: BLE001
            out.append(f"{name}=?")
    return " ".join(out) or "(none)"


def _sbom(ref: str, cancel: Optional[Callable[[], bool]] = None, timeout: int = _SCAN_TIMEOUT,
          cache_dir: str = ""):
    """SBOM：优先 syft（若存在），否则 trivy CycloneDX。"""
    if shutil.which("syft"):
        try:
            out = _run(["syft", ref, "-o", "cyclonedx-json", "--parallelism", _SYFT_PARALLELISM], timeout, cancel)
            if out.strip():
                return json.loads(out)
        except Cancelled:
            raise
        except Exception as ex:  # noqa: BLE001
            LOGGER.warning("syft failed, fallback trivy: %s", str(ex)[:500])
    args = ["image", "--image-src", "remote", "--format", "cyclonedx",
            "--scanners", "license", "--insecure"]
    if cache_dir:
        args += ["--cache-dir", cache_dir]
    return _trivy_json(args + [ref], cancel, timeout)


def _vuln_from_sbom(components: Any, cancel: Optional[Callable[[], bool]] = None,
                    timeout: int = _SCAN_TIMEOUT) -> Any:
    """用 syft 生成的 SBOM 做漏洞匹配（trivy sbom，避免重复拉取镜像）。"""
    if not isinstance(components, dict) or not components.get("components"):
        return None
    import tempfile
    with tempfile.NamedTemporaryFile("w", suffix=".cdx.json", delete=False) as fp:
        json.dump(components, fp)
        path = fp.name
    try:
        out = _run(["trivy", "sbom", "--format", "json", "--scanners", "vuln", "--insecure", path],
                   timeout, cancel)
        return json.loads(out) if out.strip() else None
    finally:
        try:
            os.unlink(path)
        except OSError:
            pass


def run_once(settings: ScannerSettings) -> bool:
    """拉取并处理一个扫描任务；无任务返回 False。"""
    base = settings.image_url.rstrip("/")
    try:
        tools = available_tools()
        task = _request(f"{base}/internal/images/scans/next?nodeId={settings.node_id}&tools={tools}",
                        settings.internal_token).get("data")
    except urllib.error.URLError as ex:
        LOGGER.warning("poll failed: %s", ex)
        return False
    if not task:
        return False
    task_id = task.get("taskId")
    ref = image_ref(full_repository(task.get("repository", ""), settings.registry_url),
                    task.get("reference", ""))
    scan_type = task.get("scanType") or "full"
    LOGGER.info("inspect task=%s ref=%s scanType=%s", task_id, ref, scan_type)

    def cancel() -> bool:
        return _is_cancelled(base, settings.internal_token, task_id)

    started = time.time()
    try:
        LOGGER.info("inspect start task=%s scanType=%s ref=%s tools=%s", task_id, scan_type, ref, available_tools())
        components = _sbom(ref, cancel)
        comp_count = len(components.get("components", [])) if isinstance(components, dict) else 0
        LOGGER.info("inspect sbom done task=%s components=%s elapsed=%.1fs",
                    task_id, comp_count, time.time() - started)
        scan = None
        vuln_count = 0
        if scan_type != "sbom":
            # 优先用 SBOM 做漏洞匹配（不重复拉镜像）；无 SBOM 时回退 trivy image
            scan = _vuln_from_sbom(components, cancel)
            if scan is None:
                LOGGER.info("inspect vuln fallback trivy image task=%s", task_id)
                scan = _trivy_json(["image", "--image-src", "remote", "--scanners", "vuln",
                                    "--format", "json", "--insecure", ref], cancel)
            if isinstance(scan, dict):
                for r in (scan.get("Results") or []):
                    vuln_count += len(r.get("Vulnerabilities") or [])
            LOGGER.info("inspect vuln done task=%s vulnerabilities=%s elapsed=%.1fs",
                        task_id, vuln_count, time.time() - started)
        payload = {"components": components, "scan": scan, "status": "succeeded"}
        LOGGER.info("inspect succeeded task=%s scanType=%s components=%s vulnerabilities=%s elapsed=%.1fs",
                    task_id, scan_type, comp_count, vuln_count, time.time() - started)
    except Cancelled:
        LOGGER.warning("inspect cancelled task=%s scanType=%s elapsed=%.1fs", task_id, scan_type,
                       time.time() - started)
        payload = {"status": "cancelled", "error": "用户取消"}
    except Exception as ex:  # noqa: BLE001
        LOGGER.error("inspect failed task=%s scanType=%s elapsed=%.1fs error=%s",
                     task_id, scan_type, time.time() - started, ex)
        payload = {"status": "failed", "error": str(ex)}
    _request(f"{base}/internal/images/scans/{task_id}/result", settings.internal_token, "POST", payload)
    return True


def main(settings: ScannerSettings) -> int:
    """扫描 worker 主循环（oneshot 由 MAAS_BUILDER_ONESHOT 控制）。"""
    oneshot = os.environ.get("MAAS_BUILDER_ONESHOT") == "1"
    LOGGER.info("[IMAGE SCANNER] start node=%s service=%s tools=%s versions=%s", settings.node_id,
                settings.image_url, available_tools() or "(none)", tool_versions())
    while True:
        if not run_once(settings):
            if oneshot:
                return 0
            time.sleep(5)
        elif oneshot:
            return 0
