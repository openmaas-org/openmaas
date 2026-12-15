# AI-MaaS - AI Model as a Service Platform
# Copyright (c) 2026 清如许 <solomonxu@163.com>
# SPDX-License-Identifier: Apache-2.0

"""数据集抓取：HuggingFace / ModelScope → 本地或流式直传。

设计：``HttpDatasetFetcher`` 收敛通用能力（手动重定向、跨主机去 Auth、Range
断点续传、429 退避、流式分片直传、sha256 校验、MinIO 侧车续传），仅把「端点差异」
下沉到 ``HuggingFaceHttpFetcher`` / ``ModelScopeHttpFetcher`` 子类。
"""

from __future__ import annotations

from pathlib import Path
from typing import Any, Protocol

_HF_DEFAULT = "https://hf-mirror.com"
_MS_DEFAULT = "https://modelscope.cn"


class DatasetFetcher(Protocol):
    """数据集抓取器契约，便于测试注入假实现。"""

    def list_files(self, repo_id: str, revision: str | None,
                   patterns: list[str] | None) -> list[tuple[str, int]]:
        """列出（过滤后的）文件清单，返回 ``[(相对路径, 字节数)]``。"""
        ...

    def download_file(self, repo_id: str, revision: str | None, rel_path: str, size: int,
                      target: Path) -> None:
        """下载单个文件到 ``target``（支持断点续传）。"""
        ...

    def snapshot(self, repo_id: str, revision: str | None, patterns: list[str] | None,
                 dest: str) -> list[Path]:
        """下载快照到 ``dest``，返回已下载文件路径列表（保留兼容）。"""
        ...


def _short_url(url: str, limit: int = 80) -> str:
    """精简 URL 用于日志：去 query，仅 host + path（截断）。"""
    import urllib.parse

    parsed = urllib.parse.urlparse(url)
    path = parsed.path if len(parsed.path) <= limit else parsed.path[:limit] + "…"
    return f"{parsed.hostname or ''}{path}"


def _hf_endpoint(value: str | None) -> str:
    """HF 端点兜底：误配为 modelscope 时回退默认镜像。"""
    if not value:
        return _HF_DEFAULT
    if "modelscope" in value:
        return _HF_DEFAULT
    return value


def _retry_after(response, fallback: float) -> float:
    """解析 ``Retry-After`` 头（秒），缺省用退避值并夹在 [1, 60] 秒内。"""
    raw = response.headers.get("retry-after")
    delay = fallback
    if raw:
        try:
            delay = float(raw)
        except ValueError:
            delay = fallback
    return max(1.0, min(60.0, delay))


def _is_hidden(path: Path, root: Path) -> bool:
    """判断相对路径是否落在任一以点开头的目录/文件内。"""
    return any(part.startswith(".") for part in path.relative_to(root).parts)


def _is_hidden_rel(rel_path: str) -> bool:
    """判断相对路径是否含以点开头的目录/文件。"""
    return any(part.startswith(".") for part in Path(rel_path).parts)


def _match_patterns(rel_path: str, patterns: list[str] | None) -> bool:
    """按 glob 模式过滤：隐藏文件恒排除；无模式则全收。"""
    import fnmatch

    if _is_hidden_rel(rel_path):
        return False
    return not patterns or any(fnmatch.fnmatch(rel_path, pat) for pat in patterns)


class HuggingFaceFetcher:
    """基于 ``huggingface_hub.snapshot_download`` 的实现（延迟导入依赖）。"""

    def __init__(self, endpoint: str, token: str = "") -> None:
        self._endpoint = _hf_endpoint(endpoint)
        self._token = token or None

    def list_files(self, repo_id: str, revision: str | None,
                   patterns: list[str] | None) -> list[tuple[str, int]]:
        """基于 ``HfApi.list_repo_tree`` 列出文件（递归）。"""
        from huggingface_hub import HfApi

        rev = revision or "main"
        api = HfApi(endpoint=self._endpoint, token=self._token)
        result: list[tuple[str, int]] = []
        for entry in api.list_repo_tree(repo_id, revision=rev, repo_type="dataset",
                                        recursive=True):
            path = getattr(entry, "path", None)
            size = getattr(entry, "size", None)
            if not path or size is None:
                continue
            if _match_patterns(path, patterns):
                result.append((path, int(size)))
        return result

    def download_file(self, repo_id: str, revision: str | None, rel_path: str, size: int,
                      target: Path) -> None:
        """基于 ``hf_hub_download`` 下载单个文件到目标位置。"""
        from huggingface_hub import hf_hub_download

        target.parent.mkdir(parents=True, exist_ok=True)
        cached = hf_hub_download(repo_id=repo_id, filename=rel_path,
                                 revision=revision or "main", repo_type="dataset",
                                 endpoint=self._endpoint, token=self._token)
        import shutil

        shutil.copyfile(cached, target)

    def snapshot(self, repo_id: str, revision: str | None, patterns: list[str] | None,
                 dest: str) -> list[Path]:
        """按允许的 glob 模式下载数据集仓库，忽略点文件后返回文件列表。"""
        from huggingface_hub import snapshot_download  # 延迟导入，保持顶层无重依赖

        dest_path = Path(dest)
        dest_path.mkdir(parents=True, exist_ok=True)
        try:
            snapshot_download(repo_id=repo_id, revision=revision, repo_type="dataset",
                              allow_patterns=patterns, local_dir=dest, endpoint=self._endpoint,
                              token=self._token)
        except Exception as ex:  # noqa: BLE001
            msg = str(ex)
            low = msg.lower()
            if "xet" in low or "cas client" in low or "xorbs" in low or "hf.co" in low:
                raise RuntimeError(
                    "dataset fetch failed: 源站 Xet/CDN 不可达（已禁用 Xet，请确认 HF 镜像可用）: " + msg) from ex
            raise
        return sorted(path for path in dest_path.rglob("*")
                      if path.is_file() and not _is_hidden(path, dest_path))


class HttpDatasetFetcher:
    """基于 httpx 的通用快照抓取基类（列文件/下载/重定向/续传/校验通用）。

    子类实现端点差异：``default_revision`` / ``_list`` / ``_resolve_url``。
    """

    source = "http"

    def __init__(self, endpoint: str, token: str = "", chunk_size: int = 8 * 1024 * 1024,
                 max_retries: int = 5, backoff: float = 2.0, timeout: float = 120.0,
                 transport=None, max_redirects: int = 16, concurrency: int = 1) -> None:
        import httpx  # 延迟导入

        primary = self._normalize_endpoint(endpoint).rstrip("/")
        self._bases = [primary, *self._fallback_bases(primary)]
        self._endpoint = primary
        self._token = token or None
        self._chunk = chunk_size
        self._max_retries = max(1, max_retries)
        self._backoff = backoff
        # read 超时为“单次 socket 读”上限，非整文件时长；大文件可长时间传输
        client_timeout = httpx.Timeout(connect=30.0, read=timeout, write=300.0, pool=30.0)
        self._client = httpx.Client(follow_redirects=False, timeout=client_timeout, transport=transport)
        self._auth_hosts = {httpx.URL(b).host for b in self._bases}
        self._last_link: str | None = None
        self._active_base = primary
        self._max_redirects = max(1, max_redirects)
        self._concurrency = max(1, concurrency)
        self._hashes: dict[str, str] = {}

    # ---- 子类端点钩子 ----
    def _normalize_endpoint(self, endpoint: str) -> str:
        return endpoint or self.default_endpoint()

    def default_endpoint(self) -> str:  # pragma: no cover - 抽象
        raise NotImplementedError

    def _fallback_bases(self, primary: str) -> list[str]:
        return []

    def default_revision(self) -> str:
        return "main"

    def normalize_revision(self, revision: str | None) -> str:
        """空/占位版本归一到源默认分支。"""
        value = (revision or "").strip()
        return value or self.default_revision()

    def _preserve_range_on_302(self) -> bool:
        return False

    def _list(self, repo_id: str, rev: str) -> list[tuple[str, int]]:  # pragma: no cover - 抽象
        raise NotImplementedError

    def _resolve_url(self, repo_id: str, rev: str, rel_path: str) -> str:  # pragma: no cover
        raise NotImplementedError

    def _auth_headers(self) -> dict:
        return {"Authorization": f"Bearer {self._token}"} if self._token else {}

    def _auth_headers_for(self, host: str) -> dict:
        """每跳鉴权头：默认仅对可信源主机附带 Bearer。"""
        if host in self._auth_hosts and self._token:
            return {"Authorization": f"Bearer {self._token}"}
        return {}

    def _validate_host(self, host: str) -> None:
        """每跳主机校验钩子（SSRF 防护由子类实现）。"""
        return None

    # ---- 通用能力 ----
    def list_files(self, repo_id: str, revision: str | None,
                   patterns: list[str] | None) -> list[tuple[str, int]]:
        """列出过滤后的文件清单。"""
        rev = self.normalize_revision(revision)
        return [(path, size) for path, size in self._list(repo_id, rev)
                if _match_patterns(path, patterns)]

    def download_file(self, repo_id: str, revision: str | None, rel_path: str, size: int,
                      target: Path) -> None:
        """下载单个文件到 ``target``。"""
        target.parent.mkdir(parents=True, exist_ok=True)
        self._download(repo_id, self.normalize_revision(revision), rel_path, size, target)

    def expected_hash(self, rel_path: str) -> str | None:
        """返回列表阶段获得的源端 sha256，无则 ``None``。"""
        return self._hashes.get(rel_path)

    def load_hashes(self, repo_id: str, rev: str, paths: list[str]) -> None:
        """按需补充源端哈希（默认无操作，子类可覆盖）。"""
        return None

    def open_download(self, repo_id: str, revision: str | None, rel_path: str,
                      offset: int = 0):
        """打开流式下载响应（跟随重定向）；``offset`` 支持 Range。"""
        rev = self.normalize_revision(revision)
        url = self._resolve_url(repo_id, rev, rel_path)
        headers = {"Range": f"bytes={offset}-"} if offset else {}
        response, _ = self._send(url, headers)
        if response.status_code == 416 and offset:
            response.close()
            return None
        if response.status_code not in (200, 206):
            response.raise_for_status()
        return response

    def snapshot(self, repo_id: str, revision: str | None, patterns: list[str] | None,
                 dest: str) -> list[Path]:
        """下载快照到 ``dest``（保留兼容入口）。"""
        import fnmatch

        rev = self.normalize_revision(revision)
        dest_path = Path(dest)
        dest_path.mkdir(parents=True, exist_ok=True)
        out: list[Path] = []
        for path, size in self._list(repo_id, rev):
            if any(part.startswith('.') for part in Path(path).parts):
                continue
            if patterns and not any(fnmatch.fnmatch(path, p) for p in patterns):
                continue
            target = dest_path / path
            target.parent.mkdir(parents=True, exist_ok=True)
            self._download(repo_id, rev, path, size, target)
            out.append(target)
        return sorted(out)

    def _send(self, url: str, headers: dict | None = None, method: str = "GET"):
        """发送请求并手动跟随重定向；跨主机去 Authorization；返回 (response, final_url)。"""
        import logging
        import urllib.parse

        logger = logging.getLogger(__name__)
        current = url
        current_method = method
        current_headers = dict(headers or {})
        visited: set[str] = set()
        for _hop in range(self._max_redirects + 1):
            if current in visited:
                raise RuntimeError("redirect loop detected: " + _short_url(current))
            visited.add(current)
            parsed = urllib.parse.urlparse(current)
            host = parsed.hostname or ""
            self._validate_host(host)
            send_headers = dict(current_headers)
            auth = self._auth_headers_for(host)
            for key, value in auth.items():
                send_headers.setdefault(key, value)
            if not auth:
                send_headers.pop("Authorization", None)
            request = self._client.build_request(current_method, current,
                                                 headers=send_headers or None)
            response = self._client.send(request, stream=True)
            location = response.headers.get("location")
            if response.status_code in (301, 302, 303, 307, 308) and location:
                target = urllib.parse.urljoin(current, location)
                target_host = urllib.parse.urlparse(target).hostname or ""
                level = logging.INFO if target_host != host else logging.DEBUG
                logger.log(level, "[DATASET REDIRECT] %s %s -> %s", response.status_code,
                           _short_url(current), _short_url(target))
                response.close()
                preserve_range = self._preserve_range_on_302() and response.status_code == 302
                if response.status_code in (302, 303) and not preserve_range:
                    current_method = "GET"
                    current_headers.pop("Range", None)
                current = target
                continue
            return response, current
        raise RuntimeError(f"too many redirects (> {self._max_redirects}): " + _short_url(url))

    def _get_json(self, url: str):
        import json
        import time

        last: Exception | None = None
        for base in self._bases:
            prefix = url.split("/api/", 1)[1]
            attempt_url = f"{base}/api/{prefix}"
            for attempt in range(1, self._max_retries + 1):
                try:
                    resp, _ = self._send(attempt_url, {"Accept": "application/json"})
                    if resp.status_code == 429:
                        time.sleep(min(30.0, self._backoff * 2 ** (attempt - 1)))
                        last = RuntimeError("list api HTTP 429 (rate limited)")
                        continue
                    if resp.status_code >= 400:
                        raise RuntimeError(f"list api HTTP {resp.status_code}")
                    self._active_base = base
                    self._last_link = resp.headers.get("link")
                    body = resp.read()
                    resp.close()
                    return json.loads(body)
                except Exception as ex:  # noqa: BLE001
                    last = ex
                    time.sleep(min(30.0, self._backoff * 2 ** (attempt - 1)))
        raise RuntimeError(str(last))

    def _download(self, repo_id: str, rev: str, path: str, size: int, target: Path) -> None:
        import random
        import time

        part = target.with_suffix(target.suffix + ".part")
        offset = part.stat().st_size if part.exists() else 0
        if offset >= size:
            part.unlink(missing_ok=True)
            offset = 0
        bases = [self._active_base] + [b for b in self._bases if b != self._active_base]
        last: Exception | None = None
        for attempt in range(1, self._max_retries + 1):
            base = bases[(attempt - 1) % len(bases)]
            url = self._download_url(base, repo_id, rev, path)
            headers = {"Range": f"bytes={offset}-"} if offset else {}
            try:
                resp, _ = self._send(url, headers)
                try:
                    if resp.status_code == 416 and offset:
                        part.unlink(missing_ok=True)
                        offset = 0
                        continue
                    if resp.status_code == 429:
                        delay = _retry_after(resp, self._backoff * 2 ** (attempt - 1))
                        last = RuntimeError(f"download HTTP 429 (rate limited) via {base}")
                        logger_warn = __import__("logging").getLogger(__name__).warning
                        logger_warn("[DATASET RETRY] 429 %s retryAfter=%.1fs attempt=%s/%s",
                                    _short_url(url), delay, attempt, self._max_retries)
                        time.sleep(delay)
                        continue
                    if resp.status_code not in (200, 206):
                        resp.raise_for_status()
                    mode = "ab" if offset and resp.status_code == 206 else "wb"
                    with open(part, mode) as fh:
                        for chunk in resp.iter_bytes(self._chunk):
                            fh.write(chunk)
                finally:
                    resp.close()
                part.replace(target)
                return
            except Exception as ex:  # noqa: BLE001
                last = ex
            if attempt < self._max_retries:
                time.sleep(self._backoff * 2 ** (attempt - 1) + random.uniform(0, 1.0))
        raise last if last is not None else RuntimeError("download failed: " + _short_url(path))

    def _download_url(self, base: str, repo_id: str, rev: str, path: str) -> str:
        """基于指定 base 构造下载 URL（子类覆盖以适配查询式端点）。"""
        return self._resolve_url(repo_id, rev, path)


class HuggingFaceHttpFetcher(HttpDatasetFetcher):
    """HuggingFace（镜像）HTTP 抓取：tree 分页 + resolve 路径式下载。"""

    source = "hf"

    def default_endpoint(self) -> str:
        return _HF_DEFAULT

    def _normalize_endpoint(self, endpoint: str) -> str:
        return _hf_endpoint(endpoint)

    def default_revision(self) -> str:
        return "main"

    def _fallback_bases(self, primary: str) -> list[str]:
        return [] if "huggingface.co" in primary else ["https://huggingface.co"]

    def _list(self, repo_id: str, rev: str) -> list[tuple[str, int]]:
        result: list[tuple[str, int]] = []
        url = f"{self._active_base}/api/datasets/{repo_id}/tree/{rev}?recursive=true"
        for _ in range(500):
            entries = self._get_json(url)
            for entry in entries:
                if entry.get("type") != "file" or entry.get("size") is None:
                    continue
                result.append((entry.get("path"), int(entry["size"])))
            link = self._last_link
            if not (link and 'rel="next"' in link):
                break
            url = link.split(";")[0].strip().strip("<>")
        if not result:
            raise RuntimeError(f"empty file list for dataset {repo_id}@{rev}")
        return result

    def _resolve_url(self, repo_id: str, rev: str, rel_path: str) -> str:
        return f"{self._active_base}/datasets/{repo_id}/resolve/{rev}/{rel_path}"

    def load_hashes(self, repo_id: str, rev: str, paths: list[str]) -> None:
        """按需批量获取路径的 LFS sha256（仅大文件调用，失败则静默退化）。"""
        import json

        if not paths:
            return
        rev = rev or "main"
        for start in range(0, len(paths), 100):
            batch = paths[start:start + 100]
            url = f"{self._active_base}/api/datasets/{repo_id}/paths-info/{rev}"
            body = json.dumps({"paths": batch}).encode("utf-8")
            try:
                resp, _ = self._send(url, {"Content-Type": "application/json"}, method="POST")
                try:
                    if resp.status_code >= 400:
                        return
                    entries = json.loads(resp.read())
                finally:
                    resp.close()
            except Exception:  # noqa: BLE001 - 哈希非必需，失败退化为大小校验
                return
            for entry in entries:
                path = entry.get("path")
                digest = (entry.get("lfs") or {}).get("oid")
                if isinstance(digest, str) and len(digest) == 64:
                    self._hashes[path] = digest


# 向后兼容别名（历史代码/测试以 RawHttpFetcher 指代 HF HTTP 抓取）
RawHttpFetcher = HuggingFaceHttpFetcher


class ModelScopeHttpFetcher(HttpDatasetFetcher):
    """ModelScope HTTP 抓取：分页 tree + 查询式下载（302→CDN，支持 Range）。"""

    source = "modelscope"

    def default_endpoint(self) -> str:
        return _MS_DEFAULT

    def _normalize_endpoint(self, endpoint: str) -> str:
        return (endpoint or _MS_DEFAULT).rstrip("/")

    def default_revision(self) -> str:
        return "master"

    def normalize_revision(self, revision: str | None) -> str:
        """ModelScope 默认分支为 ``master``；平台占位版本 main/HEAD 归一到 master。"""
        value = (revision or "").strip()
        if not value or value.lower() in ("main", "head"):
            return "master"
        return value

    def _preserve_range_on_302(self) -> bool:
        # ModelScope LFS 302 → CDN 签名 URL，CDN 支持 Range，保留断点续传
        return True

    def _list(self, repo_id: str, rev: str) -> list[tuple[str, int]]:
        import urllib.parse

        rev_q = urllib.parse.quote(rev, safe="")
        result: list[tuple[str, int]] = []
        total: int | None = None
        raw_count = 0
        page = 1
        page_size = 100
        while page <= 500:
            url = (f"{self._active_base}/api/v1/datasets/{repo_id}/repo/tree"
                   f"?Revision={rev_q}&Recursive=true&PageNumber={page}&PageSize={page_size}")
            data = self._get_json(url)
            body = data.get("Data") or {}
            files = body.get("Files") or []
            total = body.get("TotalCount", total)
            raw_count += len(files)
            for entry in files:
                if (entry.get("Type") or "").upper() == "TREE":
                    continue
                path = entry.get("Path")
                if not path:
                    continue
                result.append((path, int(entry.get("Size") or 0)))
                digest = entry.get("Sha256")
                if isinstance(digest, str) and len(digest) == 64:
                    self._hashes[path] = digest.lower()
            if not files:
                break
            if total is not None:
                if raw_count >= int(total):
                    break
            elif len(files) < page_size:
                break
            page += 1
        if not result:
            raise RuntimeError(f"empty file list for dataset {repo_id}@{rev}")
        return result

    def _resolve_url(self, repo_id: str, rev: str, rel_path: str) -> str:
        import urllib.parse

        return (f"{self._active_base}/api/v1/datasets/{repo_id}/repo"
                f"?Revision={urllib.parse.quote(rev, safe='')}"
                f"&FilePath={urllib.parse.quote(rel_path, safe='')}")

    def _download_url(self, base: str, repo_id: str, rev: str, path: str) -> str:
        import urllib.parse

        return (f"{base}/api/v1/datasets/{repo_id}/repo"
                f"?Revision={urllib.parse.quote(rev, safe='')}"
                f"&FilePath={urllib.parse.quote(path, safe='')}")


class HttpSourceFetcher(HttpDatasetFetcher):
    """通用 HTTP 源：URL 列表 / JSON 清单 / HTML 目录索引(可 glob) + 鉴权头 + SSRF 防护。

    ``repo_id`` 为基础 URL 或 ``.json`` 清单 URL；``patterns`` 可为显式 URL 列表或 glob。
    下载复用基类流式分片直传、断点续传与 sha256 校验。
    """

    source = "http"

    def __init__(self, endpoint: str = "", token: str = "", authorization: str = "",
                 allowed_hosts: list[str] | None = None, head_size: bool = False,
                 **kwargs: Any) -> None:
        super().__init__(endpoint or "http://localhost", token="", **kwargs)
        self._http_auth: dict[str, str] = {}
        if authorization:
            self._http_auth["Authorization"] = authorization
        elif token:
            self._http_auth["Authorization"] = f"Bearer {token}"
        self._allowed = [h.strip().lower() for h in (allowed_hosts or []) if h.strip()]
        self._probe_size = head_size
        self._urls: dict[str, str] = {}

    def default_endpoint(self) -> str:
        return "http://localhost"

    def _normalize_endpoint(self, endpoint: str) -> str:
        return (endpoint or "http://localhost").rstrip("/")

    def _fallback_bases(self, primary: str) -> list[str]:
        return []

    def default_revision(self) -> str:
        return ""

    def normalize_revision(self, revision: str | None) -> str:
        return (revision or "").strip()

    def _auth_headers_for(self, host: str) -> dict:
        return dict(self._http_auth)

    def _validate_host(self, host: str) -> None:
        """SSRF 防护：默认禁内网/环回/链路本地/云元数据；显式允许的主机放行。"""
        _assert_host_allowed(host, self._allowed)

    def list_files(self, repo_id: str, revision: str | None,
                   patterns: list[str] | None) -> list[tuple[str, int]]:
        import fnmatch

        self._urls.clear()
        explicit = [p for p in (patterns or []) if p.startswith(("http://", "https://"))]
        # (相对路径或None, 绝对URL, 大小)
        entries: list[tuple[str | None, str, int]] = []
        if _is_manifest_url(repo_id):
            base = repo_id.rsplit("/", 1)[0] + "/"
            for item in self._load_manifest(repo_id):
                url = item["url"]
                rel = url[len(base):] if url.startswith(base) else _url_rel_path(url)
                entries.append((rel, url, item.get("size") or 0))
        elif explicit:
            for url in explicit:
                entries.append((None, url, self._head_size(url) if self._probe_size else 0))
        else:
            for path, url in self._crawl_index(repo_id):
                if patterns and not any(fnmatch.fnmatch(path, p) for p in patterns):
                    continue
                entries.append((path, url, self._head_size(url) if self._probe_size else 0))
        result: list[tuple[str, int]] = []
        for rel, url, size in entries:
            path = rel or _url_rel_path(url)
            if not path or _is_hidden_rel(path):
                continue
            self._urls[path] = url
            if url in self._hashes:
                self._hashes[path] = self._hashes[url]
            result.append((path, int(size)))
        if not result:
            raise RuntimeError(f"no files resolved from http source {repo_id}")
        return result

    def _resolve_url(self, repo_id: str, rev: str, rel_path: str) -> str:
        import urllib.parse

        if rel_path.startswith(("http://", "https://")):
            return rel_path
        cached = self._urls.get(rel_path)
        if cached:
            return cached
        base = repo_id if repo_id.endswith("/") else repo_id + "/"
        return urllib.parse.urljoin(base, rel_path)

    def _download_url(self, base: str, repo_id: str, rev: str, path: str) -> str:
        return self._resolve_url(repo_id, rev, path)

    def _head_size(self, url: str) -> int:
        try:
            resp, _ = self._send(url, method="HEAD")
            try:
                if resp.status_code >= 400:
                    return 0
                return int(resp.headers.get("content-length") or 0)
            finally:
                resp.close()
        except Exception:  # noqa: BLE001 - 大小未知按 0 处理
            return 0

    def _load_manifest(self, url: str) -> list[dict]:
        import json
        import urllib.parse

        resp, _ = self._send(url, {"Accept": "application/json"})
        try:
            if resp.status_code >= 400:
                raise RuntimeError(f"manifest HTTP {resp.status_code}")
            data = json.loads(resp.read())
        finally:
            resp.close()
        raw = data.get("files") if isinstance(data, dict) else data
        if not isinstance(raw, list):
            raise RuntimeError("invalid manifest: expect array or {files:[...]}")
        base = url.rsplit("/", 1)[0] + "/"
        items: list[dict] = []
        for entry in raw:
            if isinstance(entry, str):
                entry = {"url": entry}
            if not isinstance(entry, dict):
                continue
            target = entry.get("url") or entry.get("path")
            if not target:
                continue
            full = target if str(target).startswith(("http://", "https://")) \
                else urllib.parse.urljoin(base, str(target))
            digest = entry.get("sha256")
            if isinstance(digest, str) and len(digest) == 64:
                self._hashes[full] = digest.lower()
                self._hashes[_url_rel_path(full)] = digest.lower()
            items.append({"url": full, "size": entry.get("size")})
        return items

    def _crawl_index(self, base: str, max_depth: int = 8) -> list[tuple[str, str]]:
        """递归解析同源 HTML 目录索引，返回 ``(相对路径, 绝对URL)``。"""
        import urllib.parse

        start = base if base.endswith("/") else base + "/"
        origin_host = urllib.parse.urlparse(start).hostname
        found: list[tuple[str, str]] = []
        seen: set[str] = set()

        def walk(dir_url: str, rel: str, depth: int) -> None:
            if dir_url in seen or depth > max_depth:
                return
            seen.add(dir_url)
            try:
                resp, _ = self._send(dir_url)
            except Exception:  # noqa: BLE001
                return
            try:
                if resp.status_code >= 400:
                    return
                html = resp.read().decode("utf-8", errors="ignore")
            finally:
                resp.close()
            for href in _parse_anchors(html):
                if href.startswith(("?", "#", "javascript:", "mailto:")):
                    continue
                target = urllib.parse.urljoin(dir_url, href)
                parsed = urllib.parse.urlparse(target)
                if parsed.hostname != origin_host or parsed.scheme not in ("http", "https"):
                    continue
                clean = parsed._replace(query="", fragment="").geturl()
                if href.endswith("/"):
                    walk(clean if clean.endswith("/") else clean + "/",
                         rel + href.strip("/") + "/", depth + 1)
                else:
                    name = urllib.parse.unquote(parsed.path.rsplit("/", 1)[-1])
                    if name:
                        found.append((rel + name, target))

        walk(start, "", 0)
        return found

    def load_hashes(self, repo_id: str, rev: str, paths: list[str]) -> None:
        return None


def _is_manifest_url(url: str) -> bool:
    return url.split("?")[0].lower().endswith(".json")


def _url_rel_path(url: str) -> str:
    import urllib.parse

    path = urllib.parse.urlparse(url).path
    return urllib.parse.unquote(path.lstrip("/"))


def _parse_anchors(html: str) -> list[str]:
    import re

    return re.findall(r'href\s*=\s*["\']([^"\']+)["\']', html, flags=re.IGNORECASE)


def _assert_host_allowed(host: str, allowed: list[str]) -> None:
    """SSRF 防护：显式允许放行；否则禁内网/环回/链路本地/保留/云元数据。"""
    import ipaddress
    import socket

    if not host:
        raise RuntimeError("blocked empty host")
    if allowed:
        lower = host.lower()
        if any(lower == a or lower.endswith("." + a) for a in allowed):
            return
    try:
        infos = socket.getaddrinfo(host, None)
    except OSError as ex:
        raise RuntimeError(f"cannot resolve host {host}: {ex}") from ex
    for info in infos:
        ip = ipaddress.ip_address(info[4][0])
        if ip.is_private or ip.is_loopback or ip.is_link_local or ip.is_multicast \
                or ip.is_reserved or ip.is_unspecified:
            raise RuntimeError(f"blocked non-public address for host {host}: {ip}")


class _FileStream:
    """本地文件流包装：供流式分片直传按块读取。"""

    def __init__(self, handle) -> None:
        self._handle = handle

    def iter_bytes(self, chunk: int = 1024 * 1024):
        while True:
            data = self._handle.read(chunk)
            if not data:
                break
            yield data

    def close(self) -> None:
        try:
            self._handle.close()
        except Exception:  # noqa: BLE001
            pass


def _assert_local_allowed(path: Path, roots: list[str]) -> None:
    """本地路径白名单校验（SSRF 等价的路径越权防护）。"""
    resolved = str(path.resolve())
    if not roots:
        raise RuntimeError("local source disabled: set MAAS_LOCAL_ALLOWED_ROOTS")
    for root in roots:
        root_resolved = str(Path(root).resolve())
        if resolved == root_resolved or resolved.startswith(root_resolved + "/"):
            return
    raise RuntimeError(f"local path not allowed: {resolved}")


class LocalPathFetcher:
    """节点宿主挂载路径数据源：递归列举目录/单文件，流式直传 MinIO。

    ``repoId`` 为容器内可见的绝对路径；受 ``allowed_roots`` 白名单限制。
    """

    source = "local"

    def __init__(self, allowed_roots: list[str] | None = None) -> None:
        self._roots = [r.strip() for r in (allowed_roots or []) if r.strip()]
        self._bases: dict[str, Path] = {}

    def list_files(self, repo_id: str, revision: str | None,
                   patterns: list[str] | None) -> list[tuple[str, int]]:
        import fnmatch

        root = Path(repo_id).expanduser()
        _assert_local_allowed(root, self._roots)
        if root.is_file():
            base = root.parent
            candidates = [root]
        elif root.is_dir():
            base = root
            candidates = [p for p in root.rglob("*") if p.is_file()]
        else:
            raise RuntimeError(f"local path not found: {repo_id}")
        self._bases[repo_id] = base
        result: list[tuple[str, int]] = []
        for path in candidates:
            rel = path.relative_to(base).as_posix()
            if _is_hidden_rel(rel):
                continue
            if patterns and not any(fnmatch.fnmatch(rel, pat) for pat in patterns):
                continue
            result.append((rel, path.stat().st_size))
        if not result:
            raise RuntimeError(f"no files resolved from local source {repo_id}")
        return result

    def _source_path(self, repo_id: str, rel: str) -> Path:
        base = self._bases.get(repo_id)
        if base is None:
            root = Path(repo_id).expanduser()
            base = root.parent if root.is_file() else root
            self._bases[repo_id] = base
        return base / rel

    def download_file(self, repo_id: str, revision: str | None, rel_path: str, size: int,
                      target: Path) -> None:
        import shutil

        target.parent.mkdir(parents=True, exist_ok=True)
        shutil.copyfile(self._source_path(repo_id, rel_path), target)

    def open_download(self, repo_id: str, revision: str | None, rel_path: str,
                      offset: int = 0):
        handle = open(self._source_path(repo_id, rel_path), "rb")
        if offset:
            handle.seek(offset)
        return _FileStream(handle)

    def expected_hash(self, rel_path: str) -> str | None:
        return None


class SftpFetcher:
    """SFTP 数据源：``repoId`` = ``sftp://user@host[:port]/path``。

    凭据来自配置（``MAAS_SFTP_*``）或 URL 内 user（口令/密钥仍走配置）。
    下载复用流式分片直传（``open_download`` 返回 SFTP 文件流）。
    """

    source = "sftp"

    def __init__(self, user: str = "", password: str = "", key_path: str = "",
                 key: str = "", allowed_hosts: list[str] | None = None,
                 auto_add_host_key: bool = True) -> None:
        self._user = user
        self._password = password
        self._key_path = key_path
        self._key = key
        self._allowed = [h.strip().lower() for h in (allowed_hosts or []) if h.strip()]
        self._auto_add = auto_add_host_key
        self._roots: dict[str, str] = {}

    @staticmethod
    def _parse(repo_id: str) -> tuple[str, int, str]:
        import urllib.parse

        parsed = urllib.parse.urlparse(repo_id)
        if parsed.scheme != "sftp":
            raise RuntimeError(f"invalid sftp repo id (expect sftp://user@host/path): {repo_id}")
        host = parsed.hostname or ""
        port = parsed.port or 22
        return host, port, urllib.parse.unquote(parsed.path or "/")

    def _connect(self, host: str, port: int, user: str):
        import paramiko

        if self._allowed:
            lower = host.lower()
            if not any(lower == a or lower.endswith("." + a) for a in self._allowed):
                raise RuntimeError(f"sftp host not allowed: {host}")
        client = paramiko.SSHClient()
        if self._auto_add:
            client.set_missing_host_key_policy(paramiko.AutoAddPolicy())
        key_obj = self._load_pkey(paramiko)
        client.connect(hostname=host, port=port, username=user,
                       password=self._password or None, pkey=key_obj, timeout=30)
        return client

    def _load_pkey(self, paramiko):
        """按常见算法尝试加载私钥（内容或文件），失败返回 None。"""
        if not (self._key or self._key_path):
            return None
        import io

        classes = [paramiko.Ed25519Key, paramiko.ECDSAKey, paramiko.RSAKey]
        last: Exception | None = None
        for cls in classes:
            try:
                if self._key:
                    return cls.from_private_key(io.StringIO(self._key))
                return cls.from_private_key_file(self._key_path)
            except Exception as ex:  # noqa: BLE001
                last = ex
        raise RuntimeError(f"cannot load sftp private key: {last}")

    def list_files(self, repo_id: str, revision: str | None,
                   patterns: list[str] | None) -> list[tuple[str, int]]:
        import fnmatch

        host, port, root = self._parse(repo_id)
        user = self._user or (repo_id.split("://", 1)[1].split("@", 1)[0]
                              if "@" in repo_id else "")
        if not user:
            raise RuntimeError("sftp user required: set MAAS_SFTP_USER or user@host in repoId")
        base = root.rstrip("/") or "/"
        self._roots[repo_id] = base
        client = self._connect(host, port, user)
        result: list[tuple[str, int]] = []
        try:
            sftp = client.open_sftp()
            try:
                self._walk(sftp, base, base, patterns, fnmatch, result)
            finally:
                sftp.close()
        finally:
            client.close()
        if not result:
            raise RuntimeError(f"no files resolved from sftp source {repo_id}")
        return result

    @staticmethod
    def _walk(sftp, base: str, cur: str, patterns, fnmatch, out: list[tuple[str, int]]) -> None:
        import stat

        for attr in sftp.listdir_attr(cur):
            remote = (cur.rstrip("/") + "/" + attr.filename)
            rel = remote[len(base):].lstrip("/") if remote.startswith(base) else attr.filename
            if stat.S_ISDIR(attr.st_mode):
                SftpFetcher._walk(sftp, base, remote, patterns, fnmatch, out)
                continue
            if _is_hidden_rel(rel):
                continue
            if patterns and not any(fnmatch.fnmatch(rel, pat) for pat in patterns):
                continue
            out.append((rel, int(attr.st_size or 0)))

    def _remote_path(self, repo_id: str, rel: str) -> str:
        base = self._roots.get(repo_id, "/").rstrip("/")
        return f"{base}/{rel}" if base else f"/{rel}"

    def _open_client(self, repo_id: str):
        host, port, _ = self._parse(repo_id)
        user = self._user or (repo_id.split("://", 1)[1].split("@", 1)[0]
                              if "@" in repo_id else "")
        client = self._connect(host, port, user)
        sftp = client.open_sftp()
        return client, sftp

    def download_file(self, repo_id: str, revision: str | None, rel_path: str, size: int,
                      target: Path) -> None:
        target.parent.mkdir(parents=True, exist_ok=True)
        client, sftp = self._open_client(repo_id)
        try:
            sftp.get(self._remote_path(repo_id, rel_path), str(target))
        finally:
            sftp.close()
            client.close()

    def open_download(self, repo_id: str, revision: str | None, rel_path: str,
                      offset: int = 0):
        client, sftp = self._open_client(repo_id)
        handle = sftp.open(self._remote_path(repo_id, rel_path), "rb")
        if offset:
            handle.seek(offset)
        if hasattr(handle, "prefetch"):
            handle.prefetch()
        return _SftpStream(handle, sftp, client)

    def expected_hash(self, rel_path: str) -> str | None:
        return None


class _SftpStream:
    """SFTP 文件流包装：读取结束/关闭时释放 sftp 与 ssh 连接。"""

    def __init__(self, handle, sftp, client) -> None:
        self._handle = handle
        self._sftp = sftp
        self._client = client

    def iter_bytes(self, chunk: int = 1024 * 1024):
        while True:
            data = self._handle.read(chunk)
            if not data:
                break
            yield data

    def close(self) -> None:
        try:
            self._handle.close()
            self._sftp.close()
            self._client.close()
        except Exception:  # noqa: BLE001
            pass
