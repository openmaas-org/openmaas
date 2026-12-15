# AI-MaaS - AI Model as a Service Platform
# Copyright (c) 2026 清如许 <solomonxu@163.com>
# SPDX-License-Identifier: Apache-2.0

"""生成 _manifest.json 并计算整体 sha256。"""

from __future__ import annotations

import hashlib
import json
from dataclasses import dataclass


@dataclass(frozen=True)
class ManifestEntry:
    """清单中的单个文件条目。"""

    path: str
    size: int
    sha256: str | None
    object_key: str


class ManifestBuilder:
    """清单构建器：整体 checksum = 规范化 JSON 的 sha256。"""

    def build(self, repo_id: str, revision_requested: str, revision_resolved: str,
              endpoint: str, files: list[ManifestEntry]) -> tuple[bytes, str, int]:
        """返回 (manifest_bytes, checksum, totalBytes)。"""
        total = sum(f.size for f in files)
        doc = {
            "repoId": repo_id,
            "revisionRequested": revision_requested,
            "revisionResolved": revision_resolved,
            "endpoint": endpoint,
            "totalBytes": total,
            "totalFiles": len(files),
            "files": [
                {"path": f.path, "size": f.size, "sha256": f.sha256, "objectKey": f.object_key}
                for f in files
            ],
        }
        raw = json.dumps(doc, sort_keys=True, separators=(",", ":")).encode("utf-8")
        return raw, hashlib.sha256(raw).hexdigest(), total
