# AI-MaaS - AI Model as a Service Platform
# Copyright (c) 2026 清如许 <solomonxu@163.com>
# SPDX-License-Identifier: Apache-2.0

"""model-puller 入口：组装配置、连接器、处理器并启动。"""

from __future__ import annotations

import asyncio
import logging
import os

from maas_runtime.config import RuntimeConfig
from maas_runtime.connector import RuntimeConnector
from maas_runtime.health import start_health_server
from maas_runtime.protocol import RuntimeType
from maas_runtime.storage import MinioStorage
from model_puller.handler import PullTaskHandler
from model_puller.manifest import ManifestBuilder
from model_puller.platform_settings import apply_platform_settings
from model_puller.pullers.base import ModelSource
from model_puller.pullers.factory import get_source
from model_puller.resume import ResumeManager
from model_puller.settings import PullerSettings
from model_puller.uploader import MinioUploader

logger = logging.getLogger(__name__)


def _apply_hf_env(settings: PullerSettings) -> None:
    """导出 HF_ENDPOINT/HF_TOKEN 供 huggingface_hub 使用（镜像不做任务级下发）。"""
    os.environ.setdefault("HF_ENDPOINT", settings.hf_endpoint)
    if settings.hf_token:
        os.environ.setdefault("HF_TOKEN", settings.hf_token)


def _apply_ms_env(settings: PullerSettings) -> None:
    """导出 MODELSCOPE_* 供 modelscope 使用。"""
    if settings.modelscope_endpoint:
        os.environ.setdefault("MODELSCOPE_ENDPOINT", settings.modelscope_endpoint)
    if settings.modelscope_cache:
        os.environ.setdefault("MODELSCOPE_CACHE", settings.modelscope_cache)
    if settings.modelscope_offline:
        os.environ.setdefault("MODELSCOPE_OFFLINE", "1")
    if settings.ms_token:
        os.environ.setdefault("MODELSCOPE_API_TOKEN", settings.ms_token)


def _runtime_config(settings: PullerSettings) -> RuntimeConfig:
    """构造 SDK 运行时配置。"""
    return RuntimeConfig(
        hub_url=settings.hub_url, runtime_type="model-puller", node_id=settings.node_id,
        tenant_id=settings.tenant_id, bootstrap_token=settings.bootstrap_token,
        minio_endpoint=settings.minio_endpoint, minio_access_key=settings.minio_access_key,
        minio_secret_key=settings.minio_secret_key, minio_secure=settings.minio_secure)


def _source_factory(settings: PullerSettings):
    """返回按 (source, token, endpoint) 构造模型源的工厂。"""
    def factory(source: str, token: str | None, endpoint: str | None) -> ModelSource:
        return get_source(source, settings, token=token, endpoint=endpoint)
    return factory


async def _ensure_bucket_loop(uploader, bucket: str, max_delay: float = 30.0) -> None:
    """后台带退避确保 bucket 存在，失败不退出进程（避免 CrashLoop 导致永不注册）。"""
    delay = 1.0
    while True:
        try:
            uploader.ensure_bucket()
            logger.info("[PULLER BOOTSTRAP] bucket ready: %s", bucket)
            return
        except Exception as ex:  # noqa: BLE001
            logger.warning("[PULLER BOOTSTRAP] ensure_bucket failed (retry in %.0fs): %s", delay, ex)
            await asyncio.sleep(delay)
            delay = min(delay * 2, max_delay)


async def main() -> None:
    """启动拉取器并常驻（断线自动重连）。"""
    settings = PullerSettings()
    apply_platform_settings(settings)
    logger.info(
        "[PULLER INIT] nodeId=%s hubUrl=%s tenantId=%s bucket=%s hfEndpoint=%s stagingDir=%s "
        "maxParallelFiles=%s chunkSize=%s progressThrottleS=%s",
        settings.node_id, settings.hub_url, settings.tenant_id, settings.minio_bucket,
        settings.hf_endpoint, settings.staging_dir, settings.max_parallel_files,
        settings.chunk_size, settings.progress_throttle_s)
    _apply_hf_env(settings)
    _apply_ms_env(settings)
    storage = MinioStorage(settings.minio_endpoint, settings.minio_access_key,
                           settings.minio_secret_key, settings.minio_secure)
    uploader = MinioUploader(storage, settings.minio_bucket)
    # 不阻塞/不因瞬时依赖退出：后台带退避确保 bucket，同时立即连 hub 注册
    asyncio.create_task(_ensure_bucket_loop(uploader, settings.minio_bucket))
    connector = RuntimeConnector(_runtime_config(settings))
    start_health_server(name="model-puller")
    handler = PullTaskHandler(connector, settings, _source_factory(settings), uploader,
                              ResumeManager(settings.staging_dir), ManifestBuilder())
    connector.register_handler(RuntimeType.MODEL_PULLER, handler)
    await connector.run_forever()


if __name__ == "__main__":
    import logging

    logging.basicConfig(
        level=os.environ.get("MAAS_LOG_LEVEL", "INFO").upper(),
        format="%(asctime)s %(levelname)s %(name)s:%(lineno)d %(message)s")
    asyncio.run(main())
