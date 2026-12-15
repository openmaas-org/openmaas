# AI-MaaS - AI Model as a Service Platform
# Copyright (c) 2026 清如许 <solomonxu@163.com>
# SPDX-License-Identifier: Apache-2.0

"""直传编排：收集文件、分片上传（断点续传）、并发与收尾。"""

from __future__ import annotations

import fnmatch
import hashlib
import os
from concurrent.futures import ThreadPoolExecutor, as_completed
from pathlib import Path
from typing import Callable

import httpx

from maas_dataset_cli import state as upload_state
from maas_dataset_cli.client import GatewayClient, GatewayError

DEFAULT_PART_SIZE = 16 * 1024 * 1024


def collect_files(paths: list[str], includes: list[str] | None,
                  excludes: list[str] | None) -> list[tuple[Path, str]]:
    """展开路径为 ``(绝对路径, 相对路径)``；目录递归，保留相对结构。"""
    result: list[tuple[Path, str]] = []
    for raw in paths:
        path = Path(raw).expanduser()
        if path.is_file():
            base = path.parent
            candidates = [path]
        elif path.is_dir():
            base = path
            candidates = [p for p in path.rglob("*") if p.is_file()]
        else:
            raise GatewayError(f"路径不存在: {raw}")
        for file in candidates:
            rel = file.relative_to(base).as_posix()
            if any(part.startswith(".") for part in Path(rel).parts):
                continue
            if includes and not any(fnmatch.fnmatch(rel, pat) for pat in includes):
                continue
            if excludes and any(fnmatch.fnmatch(rel, pat) for pat in excludes):
                continue
            result.append((file, rel))
    return sorted(result, key=lambda item: item[1])


def sha256_of(path: Path, chunk: int = 4 * 1024 * 1024) -> str:
    """流式计算文件 sha256。"""
    digest = hashlib.sha256()
    with open(path, "rb") as handle:
        for block in iter(lambda: handle.read(chunk), b""):
            digest.update(block)
    return digest.hexdigest()


def _put_whole(url: str, path: Path, size: int, client: httpx.Client) -> None:
    with open(path, "rb") as handle:
        resp = client.put(url, content=handle, headers={"Content-Length": str(size)})
    if resp.status_code >= 400:
        raise GatewayError(f"整对象上传失败 HTTP {resp.status_code}")


def _put_part(url: str, data: bytes, client: httpx.Client) -> str:
    resp = client.put(url, content=data)
    if resp.status_code >= 400:
        raise GatewayError(f"分片上传失败 HTTP {resp.status_code}")
    etag = (resp.headers.get("etag") or resp.headers.get("ETag") or "").strip('"')
    if not etag:
        raise GatewayError("分片响应缺少 ETag")
    return etag


def upload_file(client: GatewayClient, dataset_id: str, abs_path: Path, rel: str,
                part_size: int, use_state: bool, want_sha: bool,
                put_client: httpx.Client,
                log: Callable[[str], None]) -> dict:
    """上传单个文件（小文件整对象 / 大文件分片续传），返回 finalize 条目。"""
    size = abs_path.stat().st_size
    mtime_ns = abs_path.stat().st_mtime_ns
    resume = upload_state.load(dataset_id, rel, size, mtime_ns) if use_state else None
    if resume is None:
        init = client.init_upload(dataset_id, rel, size)
        if init.get("mode") == "put":
            _put_whole(init["uploadUrl"], abs_path, size, put_client)
            log(f"✓ {rel} ({size} B, 单次)")
        else:
            resume = {"key": init["key"], "uploadId": init["uploadId"],
                      "partSize": init.get("partSize") or part_size, "parts": {}}
            if use_state:
                upload_state.save(dataset_id, rel, size, mtime_ns, resume)
    if resume is not None:
        _upload_parts(client, dataset_id, abs_path, rel, size, resume, use_state, mtime_ns,
                      put_client)
        log(f"✓ {rel} ({size} B, 分片)")
    entry = {"path": rel, "size": size}
    if want_sha:
        entry["sha256"] = sha256_of(abs_path)
    return entry


def _upload_parts(client: GatewayClient, dataset_id: str, abs_path: Path, rel: str,
                  size: int, resume: dict, use_state: bool, mtime_ns: int,
                  put_client: httpx.Client) -> None:
    part_size = int(resume.get("partSize") or DEFAULT_PART_SIZE)
    count = max(1, (size + part_size - 1) // part_size)
    parts: dict[str, str] = {str(k): v for k, v in (resume.get("parts") or {}).items()}
    with open(abs_path, "rb") as handle:
        for number in range(1, count + 1):
            if str(number) in parts:
                continue
            handle.seek((number - 1) * part_size)
            data = handle.read(part_size)
            url = client.presign_part(dataset_id, resume["key"], resume["uploadId"], number)
            parts[str(number)] = _put_part(url, data, put_client)
            resume["parts"] = parts
            if use_state:
                upload_state.save(dataset_id, rel, size, mtime_ns, resume)
    items = [{"partNumber": int(k), "etag": v} for k, v in sorted(parts.items(),
                                                                 key=lambda kv: int(kv[0]))]
    client.complete(dataset_id, resume["key"], resume["uploadId"], items)
    if use_state:
        upload_state.clear(dataset_id, rel, size, mtime_ns)


def upload_all(client: GatewayClient, dataset_id: str, files: list[tuple[Path, str]],
               part_size: int, concurrency: int, use_state: bool, want_sha: bool,
               log: Callable[[str], None],
               put_client: httpx.Client | None = None) -> list[dict]:
    """并发上传所有文件，返回 finalize 条目。"""
    timeout = httpx.Timeout(connect=30.0, read=None, write=None, pool=30.0)
    entries: list[dict] = []
    own_client = put_client is None
    transport_client = put_client if put_client is not None else httpx.Client(timeout=timeout)
    try:
        with ThreadPoolExecutor(max_workers=max(1, concurrency)) as pool:
            futures = {
                pool.submit(upload_file, client, dataset_id, abs_path, rel, part_size,
                            use_state, want_sha, transport_client, log): rel
                for abs_path, rel in files
            }
            for future in as_completed(futures):
                try:
                    entries.append(future.result())
                except Exception as ex:  # noqa: BLE001 - 汇总报错
                    raise GatewayError(f"上传失败 {futures[future]}: {ex}") from ex
    finally:
        if own_client:
            transport_client.close()
    return entries
