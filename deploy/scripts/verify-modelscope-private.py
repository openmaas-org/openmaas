#!/usr/bin/env python3
# AI-MaaS - AI Model as a Service Platform
# Copyright (c) 2026 清如许 <solomonxu@163.com>
# SPDX-License-Identifier: Apache-2.0

"""ModelScope 私有仓库 Token/文件列表验证。

用法：
  MODELSCOPE_TOKEN=... MODELSCOPE_REPO=Org/Model python3 deploy/scripts/verify-modelscope-private.py

可选：
  MODELSCOPE_REVISION=master
  MODELSCOPE_ENDPOINT=https://modelscope.cn
"""

from __future__ import annotations

import asyncio
import os
import tempfile
from pathlib import Path

from model_puller.pullers.modelscope import ModelScopeSource


async def main() -> None:
    token = os.environ.get("MODELSCOPE_TOKEN", "").strip()
    repo = os.environ.get("MODELSCOPE_REPO", "").strip()
    revision = os.environ.get("MODELSCOPE_REVISION", "master")
    endpoint = os.environ.get("MODELSCOPE_ENDPOINT", "https://modelscope.cn")
    if not token or not repo:
        raise SystemExit("MODELSCOPE_TOKEN 和 MODELSCOPE_REPO 必须设置")

    source = ModelScopeSource(endpoint, token, None, False, 1024 * 1024)
    files = await source.list_files(repo, revision)
    total = sum(item.size for item in files)
    print(f"repo={repo} revision={revision} files={len(files)} totalBytes={total}")
    for item in files[:50]:
        print(f"  {item.path} size={item.size} sha256={item.sha256}")

    config = next((item for item in files if item.path == "config.json"), None)
    if config is not None:
        out = Path(tempfile.mkdtemp()) / "config.json"
        async def noop(_: int) -> None:
            return None
        await source.download_file(repo, revision, config, out, 0, noop)
        print(f"config.json downloaded bytes={out.stat().st_size}")
        print(out.read_text(encoding="utf-8", errors="ignore")[:200])


if __name__ == "__main__":
    asyncio.run(main())
