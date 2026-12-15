# AI-MaaS - AI Model as a Service Platform
# Copyright (c) 2026 清如许 <solomonxu@163.com>
# SPDX-License-Identifier: Apache-2.0

"""provenance sidecar 入口：标准库 HTTP 服务（health/capabilities/scan）。"""

from __future__ import annotations

import json
import logging
import os
from http.server import BaseHTTPRequestHandler, ThreadingHTTPServer

from provenance_service.handler import ProvenanceHandler
from provenance_service.settings import ProvenanceSettings

logger = logging.getLogger(__name__)


class _Handler(BaseHTTPRequestHandler):
    service: ProvenanceHandler

    def log_message(self, fmt, *args):  # noqa: ANN001 - 静默访问日志
        logger.debug("[PROVENANCE HTTP] " + fmt, *args)

    def _send(self, code: int, body: dict) -> None:
        data = json.dumps(body, ensure_ascii=False).encode("utf-8")
        self.send_response(code)
        self.send_header("Content-Type", "application/json; charset=utf-8")
        self.send_header("Content-Length", str(len(data)))
        self.end_headers()
        self.wfile.write(data)

    def do_GET(self) -> None:  # noqa: N802
        if self.path.startswith("/healthz/live"):
            self._send(200, {"status": "ok"})
        elif self.path.startswith("/capabilities"):
            self._send(200, self.service.capabilities())
        else:
            self._send(404, {"error": "not found"})

    def do_POST(self) -> None:  # noqa: N802
        if not self.path.startswith("/scan"):
            self._send(404, {"error": "not found"})
            return
        length = int(self.headers.get("Content-Length", "0"))
        try:
            payload = json.loads(self.rfile.read(length) or b"{}")
        except Exception:  # noqa: BLE001
            self._send(400, {"error": "bad json"})
            return
        try:
            result = self.service.scan(payload)
            self._send(200, result)
        except Exception as ex:  # noqa: BLE001
            logger.warning("[PROVENANCE SCAN] failed: %s", ex)
            self._send(200, {"status": "unavailable", "error": str(ex)})


def main() -> None:
    logging.basicConfig(
        level=os.environ.get("MAAS_LOG_LEVEL", "INFO").upper(),
        format="%(asctime)s %(levelname)s %(name)s:%(lineno)d %(message)s")
    settings = ProvenanceSettings()
    service = ProvenanceHandler(settings)
    _Handler.service = service
    logger.info("[PROVENANCE INIT] port=%s enabled=%s mode=%s cacheDir=%s dbRoot=%s",
                settings.port, settings.enabled, settings.default_mode,
                settings.cache_dir, settings.db_root)
    server = ThreadingHTTPServer(("0.0.0.0", settings.port), _Handler)  # noqa: S104
    server.serve_forever()


if __name__ == "__main__":
    main()
