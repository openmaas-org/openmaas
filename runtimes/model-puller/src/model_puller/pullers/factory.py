# AI-MaaS - AI Model as a Service Platform
# Copyright (c) 2026 清如许 <solomonxu@163.com>
# SPDX-License-Identifier: Apache-2.0

"""模型源工厂：按 source 构造 HuggingFace / ModelScope 客户端。"""

from __future__ import annotations

from model_puller.pullers.base import ModelSource
from model_puller.pullers.huggingface import HuggingFaceSource
from model_puller.pullers.modelscope import ModelScopeSource
from model_puller.settings import PullerSettings

SUPPORTED_SOURCES = ("hf", "modelscope")


def get_source(source: str | None, settings: PullerSettings,
               token: str | None = None, endpoint: str | None = None) -> ModelSource:
    """按来源构造客户端；未知来源抛 ValueError。

    @param source   来源（hf/modelscope）
    @param settings 拉取器配置
    @param token    token（secretRef 解析结果，可空）
    @param endpoint 任务级端点覆盖，可空（默认取配置）
    """
    normalized = (source or "hf").lower()
    if normalized == "hf":
        return HuggingFaceSource(
            endpoint=_hf_endpoint(endpoint or settings.hf_endpoint),
            token=token or settings.hf_token or None,
            chunk_size=settings.chunk_size,
            max_retries=settings.max_retries,
            backoff_base=settings.retry_backoff_base,
            connect_timeout=settings.connect_timeout_s,
            read_timeout=settings.read_timeout_s,
            official_endpoint=settings.hf_official_endpoint)
    if normalized == "modelscope":
        return ModelScopeSource(
            endpoint=_ms_endpoint(endpoint or settings.modelscope_endpoint),
            token=token or settings.ms_token or None,
            cache_dir=settings.modelscope_cache or None,
            offline=settings.modelscope_offline,
            chunk_size=settings.chunk_size)
    raise ValueError(f"unsupported source: {source}")


_HF_DEFAULT = "https://hf-mirror.com"
_MS_DEFAULT = "https://modelscope.cn"


def _hf_endpoint(value: str | None) -> str:
    """HF 源端点兜底：误配为 modelscope 时回退默认镜像（避免跨源解析失败）。"""
    if not value:
        return _HF_DEFAULT
    if "modelscope" in value:
        import logging
        logging.getLogger(__name__).warning(
            "[PULLER SOURCE] hf endpoint misconfigured (%s), fallback to %s", value, _HF_DEFAULT)
        return _HF_DEFAULT
    return value


def _ms_endpoint(value: str | None) -> str:
    """ModelScope 源端点兜底：误配为 hf-mirror 时回退默认端点。"""
    if not value:
        return _MS_DEFAULT
    if "hf-mirror" in value or "huggingface" in value:
        import logging
        logging.getLogger(__name__).warning(
            "[PULLER SOURCE] modelscope endpoint misconfigured (%s), fallback to %s", value, _MS_DEFAULT)
        return _MS_DEFAULT
    return value
