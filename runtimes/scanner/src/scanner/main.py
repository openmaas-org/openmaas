"""镜像扫描器入口（scanner）：轮询并执行扫描任务。"""

from __future__ import annotations

import logging
import os
import time

from scanner.inspector import available_tools, run_once, tool_versions
from scanner.settings import ScannerSettings
from maas_runtime.health import start_health_server

logging.basicConfig(level=logging.INFO, force=True,
                    format="%(asctime)s %(levelname)s [%(name)s] %(message)s",
                    datefmt="%Y-%m-%d %H:%M:%S")

LOGGER = logging.getLogger("image-scanner")


def main() -> int:
    """扫描 worker 主循环（oneshot 由 MAAS_SCANNER_ONESHOT 控制）。"""
    start_health_server(name="image-scanner")
    settings = ScannerSettings.from_env()
    oneshot = os.environ.get("MAAS_SCANNER_ONESHOT") == "1"
    LOGGER.info("[IMAGE SCANNER] start node=%s service=%s tools=%s versions=%s", settings.node_id,
                settings.image_url, available_tools() or "(none)", tool_versions())
    while True:
        if not run_once(settings):
            if oneshot:
                return 0
            time.sleep(5)
        elif oneshot:
            return 0


if __name__ == "__main__":
    raise SystemExit(main())
