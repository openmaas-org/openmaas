"""镜像构建器入口：注册/拉取任务/执行/上报。"""

from __future__ import annotations

import logging
import os
import time

from image_builder.client import ImageServiceClient
from image_builder.executor import BuildExecutor
from image_builder.reporter import EventReporter
from image_builder.settings import BuilderSettings

logging.basicConfig(level=logging.INFO, force=True,
                    format="%(asctime)s %(levelname)s [%(name)s] %(message)s",
                    datefmt="%Y-%m-%d %H:%M:%S")


def main() -> int:
    """运行构建器（HTTP 轮询模式；WS 模式见 P2 增强）。"""
    settings = BuilderSettings.from_env()
    client = ImageServiceClient(settings.image_url, settings.internal_token, settings.node_id, settings.name,
                                settings.host, event_retries=settings.event_retries,
                                event_backoff_ms=settings.event_backoff_ms,
                                event_max_backoff_ms=settings.event_max_backoff_ms)
    reporter = EventReporter(client, settings.event_spool_dir)
    executor = BuildExecutor(settings.backend, settings.work_dir, settings.registry_url,
                             settings.scan, settings.sbom, settings.sign,
                             settings.cache_ref, settings.offline,
                             settings.cosign_key,
                             settings.cosign_insecure, settings.registry_user,
                             settings.registry_password, settings.push, settings.tz)
    oneshot = os.environ.get("MAAS_BUILDER_ONESHOT") == "1"
    logging.info("[IMAGE BUILDER] start node=%s backend=%s service=%s oneshot=%s spool=%s",
                 settings.node_id, settings.backend, settings.image_url, oneshot, settings.event_spool_dir)
    reporter.flush()
    while True:
        task = client.poll_next()
        if not task:
            if oneshot:
                return 0
            reporter.flush()
            time.sleep(5)
            continue
        build_id = str(task.get("buildId"))
        spec = task.get("spec") or {}
        if isinstance(spec, str):
            import json
            spec = json.loads(spec)
        emit = reporter.emitter(build_id)
        try:
            emit("progress", {"phase": "prepare", "percent": 10})
            image = executor.build(build_id, spec, emit)
            emit("progress", {"phase": "push", "percent": 100})
            emit("result", {"status": "succeeded", "image": image})
        except Exception as ex:  # noqa: BLE001
            emit("error", {"code": "BUILD_FAILED", "message": str(ex)})
        reporter.flush()
        if oneshot:
            return 0
    return 0


if __name__ == "__main__":
    raise SystemExit(main())
