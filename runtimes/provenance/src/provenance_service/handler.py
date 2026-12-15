# AI-MaaS - AI Model as a Service Platform
# Copyright (c) 2026 清如许 <solomonxu@163.com>
# SPDX-License-Identifier: Apache-2.0

"""溯源处理：下载模型 → 调用 provenancekit CLI → 解析血缘结果。"""

from __future__ import annotations

import json
import logging
import os
import shutil
import subprocess
import tempfile
from pathlib import Path

from provenance_service.settings import ProvenanceSettings

logger = logging.getLogger(__name__)

# metadata 模式需要的文件（配置/tokenizer/许可）
_METADATA_NAMES = (
    "config.json", "generation_config.json", "tokenizer.json", "tokenizer_config.json",
    "special_tokens_map.json", "added_tokens.json", "vocab.json", "vocab.txt", "merges.txt",
    "tokenizer.model", "README.md", "LICENSE", "LICENSE.txt", "LICENSE.md",
)


class ProvenanceHandler:
    """provenance sidecar 业务处理。"""

    def __init__(self, settings: ProvenanceSettings) -> None:
        self._settings = settings

    def capabilities(self) -> dict:
        """上报工具/指纹可用性。"""
        cli = shutil.which(self._settings.cli)
        fingerprints = self._fingerprints_installed()
        return {
            "enabled": self._settings.enabled,
            "cli": bool(cli),
            "fingerprints": fingerprints,
            "defaultMode": self._settings.default_mode,
            "tools": {"provenancekit": Path(cli).name if cli else "none",
                      "fingerprints": "installed" if fingerprints else "none"},
        }

    def scan(self, payload: dict) -> dict:
        """分析模型来源；失败降级为 unavailable。"""
        if not self._settings.enabled:
            return {"status": "skipped", "reason": "disabled"}
        prefix = payload.get("storagePrefix")
        if not prefix:
            return {"status": "unavailable", "error": "missing storagePrefix"}
        mode = payload.get("mode") or self._settings.default_mode
        if not shutil.which(self._settings.cli):
            return {"status": "unavailable", "error": "provenancekit cli not found"}
        bucket, key = self._parse_uri(prefix)
        work = Path(tempfile.mkdtemp(prefix="prov-", dir=self._prepare_work_dir()))
        try:
            files = self._download(bucket, key, work, mode)
            if not files:
                return {"status": "unavailable", "error": "no suitable files"}
            result = self._run_cli(work)
            return {"status": "ok", "mode": mode, "result": result}
        except Exception as ex:  # noqa: BLE001 - 失败降级
            logger.warning("[PROVENANCE SCAN] failed: %s", ex)
            return {"status": "unavailable", "error": str(ex)}
        finally:
            shutil.rmtree(work, ignore_errors=True)

    def _run_cli(self, work: Path) -> dict:
        cmd = [self._settings.cli, "scan", str(work), "--json", "--plain",
               "--top-k", str(self._settings.top_k),
               "--threshold", str(self._settings.threshold)]
        env = dict(os.environ)
        env["PROVENANCEKIT_CACHE_DIR"] = self._settings.cache_dir
        env["HF_HUB_DISABLE_XET"] = "1"
        if self._settings.db_root:
            env["PROVENANCEKIT_DB_ROOT"] = self._settings.db_root
        proc = subprocess.run(cmd, capture_output=True, text=True,  # noqa: S603
                              timeout=self._settings.timeout_s, check=False, env=env)
        if proc.returncode != 0:
            raise RuntimeError((proc.stderr or proc.stdout or "cli failed").strip()[:500])
        return _summary(json.loads(proc.stdout))

    def _download(self, bucket: str, key: str, work: Path, mode: str) -> list[str]:
        from minio import Minio  # 延迟导入

        client = Minio(self._settings.minio_endpoint, access_key=self._settings.minio_access_key,
                       secret_key=self._settings.minio_secret_key, secure=self._settings.minio_secure)
        files: list[str] = []
        total = 0
        for obj in client.list_objects(bucket, prefix=key, recursive=True):
            rel = obj.object_name[len(key):]
            if not rel or rel.startswith("_"):
                continue
            name = rel.rsplit("/", 1)[-1]
            if mode != "weights" and name not in _METADATA_NAMES:
                continue
            if mode == "weights":
                total += int(obj.size or 0)
                if self._settings.max_bytes > 0 and total > self._settings.max_bytes:
                    break
            dest = work / rel
            dest.parent.mkdir(parents=True, exist_ok=True)
            client.fget_object(bucket, obj.object_name, str(dest))
            files.append(rel)
        return files

    def _fingerprints_installed(self) -> bool:
        candidates = [Path(self._settings.db_root)] if self._settings.db_root else []
        try:
            import provenancekit  # type: ignore

            candidates.append(Path(provenancekit.__file__).parent
                              / "data/database/features/deep-signals")
        except Exception:  # noqa: BLE001
            pass
        for c in candidates:
            if c and c.exists() and any(c.glob("**/*.parquet")):
                return True
        return False

    def _prepare_work_dir(self) -> str:
        self._settings.work_dir.mkdir(parents=True, exist_ok=True)
        return str(self._settings.work_dir)

    @staticmethod
    def _parse_uri(uri: str) -> tuple[str, str]:
        rest = uri[len("s3://"):] if uri.startswith("s3://") else uri
        bucket, _, key = rest.partition("/")
        return bucket, key


def _summary(doc: dict) -> dict:
    """裁剪 CLI JSON 为入库/展示所需字段。"""
    matches = doc.get("matches") or doc.get("results") or []
    top = matches[0] if matches else {}
    scores = top.get("scores") or {}
    return {
        "family": top.get("family_name"),
        "familyId": top.get("family_id"),
        "matchType": top.get("match_type"),
        "decision": top.get("provenance_decision"),
        "pipelineScore": scores.get("pipeline_score"),
        "identityScore": scores.get("identity_score"),
        "tokenizerScore": scores.get("tokenizer_score"),
        "topK": [
            {"model": m.get("model_id"), "family": m.get("family_name"),
             "score": (m.get("scores") or {}).get("pipeline_score"),
             "decision": m.get("provenance_decision")}
            for m in matches
        ],
        "elapsedMs": doc.get("elapsed_ms"),
    }
