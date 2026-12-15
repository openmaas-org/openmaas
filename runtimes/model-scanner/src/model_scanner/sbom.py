# AI-MaaS - AI Model as a Service Platform
# Copyright (c) 2026 清如许 <solomonxu@163.com>
# SPDX-License-Identifier: Apache-2.0

"""SBOM（CycloneDX 最小实现）与权重溯源 JSON 生成。

- SBOM：默认自研最小 CycloneDX（文件清单 + 哈希，复用拉取清单，不二次读盘）；
  如节点具备 `cdxgen` 且提供本地物料目录，可由其增强（P2 预留）。
- 溯源：记录来源、版本、哈希清单、节点与工具版本、生成时间。
"""

from __future__ import annotations

import json
from datetime import datetime, timezone


def _dumps(doc: dict) -> bytes:
    return json.dumps(doc, ensure_ascii=False, sort_keys=True, separators=(",", ":")).encode("utf-8")


def build_sbom(*, model_id: int, revision: str, variant_name: str, manifest: dict) -> dict:
    """由拉取清单生成最小 CycloneDX SBOM。"""
    components = []
    for item in (manifest.get("files") or []):
        sha = item.get("sha256")
        comp = {"type": "file", "name": str(item.get("path", ""))}
        if sha:
            comp["hashes"] = [{"alg": "SHA-256", "content": sha}]
        components.append(comp)
    return {
        "bomFormat": "CycloneDX",
        "specVersion": "1.5",
        "version": 1,
        "metadata": {
            "timestamp": datetime.now(timezone.utc).isoformat(),
            "component": {"type": "machine-learning-model",
                          "name": f"{model_id}:{revision}:{variant_name}"},
        },
        "components": components,
    }


def build_provenance(*, model_id: int, revision: str, variant_name: str, storage_prefix: str,
                     manifest: dict, node_id: str, tool_versions: dict[str, str],
                     provenance_kit: dict | None = None) -> dict:
    """生成权重溯源 JSON（可并入 provenancekit 血缘结果）。"""
    doc = {
        "baseModelId": model_id,
        "revision": revision,
        "variant": variant_name,
        "storagePrefix": storage_prefix,
        "generatedAt": datetime.now(timezone.utc).isoformat(),
        "nodeId": node_id,
        "toolVersions": tool_versions,
        "manifest": {
            "repoId": manifest.get("repoId"),
            "revisionResolved": manifest.get("revisionResolved"),
            "endpoint": manifest.get("endpoint"),
            "totalFiles": manifest.get("totalFiles"),
            "totalBytes": manifest.get("totalBytes"),
        },
    }
    if provenance_kit is not None:
        doc["provenanceKit"] = provenance_kit
    return doc


def write_artifacts(storage, bucket: str, variant, *, model_id: int, revision: str,
                    manifest: dict, node_id: str, tool_versions: dict[str, str],
                    settings, provenance_kit: dict | None = None,
                    output_prefix: str | None = None) -> tuple[str | None, str | None]:
    """生成并上传 SBOM/溯源，返回 (sbomUri, provenanceUri)。"""
    sbom_uri = None
    prov_uri = None
    base = output_prefix or variant.prefix
    if settings.sbom_enabled:
        sbom = build_sbom(model_id=model_id, revision=revision,
                          variant_name=variant.variant, manifest=manifest)
        sbom_uri = storage.put_bytes(bucket, base + "sbom.cdx.json", _dumps(sbom))
    if settings.provenance_enabled:
        prov = build_provenance(model_id=model_id, revision=revision, variant_name=variant.variant,
                                storage_prefix=f"s3://{bucket}/{variant.prefix}",
                                manifest=manifest, node_id=node_id, tool_versions=tool_versions,
                                provenance_kit=provenance_kit)
        prov_uri = storage.put_bytes(bucket, base + "provenance.json", _dumps(prov))
    return sbom_uri, prov_uri
