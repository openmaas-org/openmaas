# AI-MaaS - AI Model as a Service Platform
# Copyright (c) 2026 清如许 <solomonxu@163.com>
# SPDX-License-Identifier: Apache-2.0

"""模型/适配器本地化与兼容性校验。

约定：
- 运行时只接收平台下发的 ``baseModelUri`` / ``loraUri``（s3:// 或本地目录），
  禁止用户直接传 lora_path；
- ``ensure_*_local`` 把 s3:// 前缀拉到本地缓存目录后返回本地路径；
- ``validate_lora_compatible`` 校验适配器目录合法且与基模匹配，不通过则抛错，
  避免「lora_path 不存在却静默退化成基模」。
"""

from __future__ import annotations

import json
import logging
from pathlib import Path

from inference_worker.cache import ModelCache
from inference_worker.fetcher import MinioFetcher

logger = logging.getLogger(__name__)

ADAPTER_CONFIG = "adapter_config.json"


class ModelLoadError(RuntimeError):
    """模型/适配器加载前置校验失败。"""


class ModelLoader:
    """基模 / LoRA 适配器本地化与校验。"""

    def __init__(self, fetcher: MinioFetcher, cache_dir: str | Path,
                 tenant_id: int = 0) -> None:
        self._fetcher = fetcher
        self._cache_dir = Path(cache_dir)
        self._cache = ModelCache(self._cache_dir, fetcher, tenant_id)
        self._tenant_id = tenant_id

    @property
    def cache(self) -> ModelCache:
        """共享缓存实例（供 GC 使用）。"""
        return self._cache

    def ensure_base_model_local(self, base_model_uri: str, endpoint_id: str,
                                base_digest: str | None = None) -> str:
        """基模本地化：优先按 base_digest，否则按 URI/manifest 跨端点共享。"""
        return self._ensure(base_model_uri, endpoint_id, "base", required=True,
                            base_digest=base_digest)

    def ensure_lora_local(self, lora_uri: str, endpoint_id: str,
                          base_digest: str | None = None,
                          adapter_digest: str | None = None) -> str:
        """LoRA 本地化：有 digest 时绑定 base+adapter，否则按 URI 共享。"""
        return self._ensure(lora_uri, endpoint_id, "lora", required=True,
                            base_digest=base_digest,
                            adapter_digest=adapter_digest)

    def validate_lora_compatible(self, base_model_local: str,
                                 lora_local: str) -> None:
        """校验适配器目录合法且 base 匹配；不匹配仅告警，缺失则抛错。"""
        adapter_dir = Path(lora_local)
        adapter_cfg = adapter_dir / ADAPTER_CONFIG
        if adapter_dir.is_dir() and not adapter_cfg.exists():
            # 允许传入单个 safetensors 文件所在目录，但 adapter_config 必须存在
            raise ModelLoadError(f"adapter_config.json not found in {adapter_dir}")
        if not adapter_cfg.exists():
            raise ModelLoadError(f"LoRA adapter not found: {adapter_dir}")
        try:
            cfg = json.loads(adapter_cfg.read_text(encoding="utf-8"))
        except (OSError, ValueError) as ex:
            raise ModelLoadError(f"invalid adapter_config.json: {ex}") from ex
        adapter_base = str(cfg.get("base_model_name_or_path") or "")
        if not adapter_base:
            logger.warning("[LOADER] adapter 未记录 base_model_name_or_path，跳过匹配校验")
            return
        base_name = _base_name(base_model_local)
        if base_name and not _compatible(adapter_base, base_name):
            logger.warning("[LOADER] adapter.base=%s 与 base=%s 可能不匹配",
                           adapter_base, base_name)

    # ---------- 内部 ----------
    def _ensure(self, uri: str | None, endpoint_id: str, kind: str,
                required: bool, base_digest: str | None = None,
                adapter_digest: str | None = None) -> str:
        if not uri:
            if required:
                raise ModelLoadError(f"{kind} uri is required")
            return ""
        if not uri.startswith("s3://"):
            # 本地目录：仍要求存在
            if not Path(uri).exists():
                raise ModelLoadError(f"{kind} path not found: {uri}")
            return uri
        logger.info("[LOADER] cache ensure kind=%s uri=%s endpoint=%s base=%s adapter=%s",
                    kind, uri, endpoint_id, base_digest, adapter_digest)
        return str(self._cache.ensure(uri, kind, base_digest=base_digest,
                                      adapter_digest=adapter_digest))


def _base_name(path: str) -> str:
    """取基模目录名（s3 前缀末段/本地目录名）。"""
    cleaned = path.rstrip("/")
    return cleaned.rsplit("/", 1)[-1]


def _compatible(adapter_base: str, base_name: str) -> bool:
    """宽松匹配：忽略大小写与结尾斜杠，任一包含另一方即视为匹配。"""
    a = adapter_base.rstrip("/").lower()
    b = base_name.rstrip("/").lower()
    return a == b or a.endswith(b) or b.endswith(a) or b in a or a in b
