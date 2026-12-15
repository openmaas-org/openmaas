"""运行时健康检查服务（共享）。

在容器内起一个轻量 HTTP 服务（默认端口 ``MAAS_HEALTH_PORT``=8001），供 Docker/Compose HEALTHCHECK 探活：

- ``GET /healthz/live``  进程存活（恒 200）
- ``GET /healthz/ready`` 业务就绪（由 ``ready`` 回调决定；默认恒就绪）
- ``GET /healthz``       兼容（等同 ready）

用法::

    from maas_runtime.health import start_health_server
    start_health_server(name="model-puller", ready=lambda: connector.connected)
"""

from __future__ import annotations

import json
import logging
import os
import threading
from http.server import BaseHTTPRequestHandler, ThreadingHTTPServer
from typing import Any, Callable, Optional

logger = logging.getLogger(__name__)


def _make_handler(name: str, ready: Optional[Callable[[], bool]],
                  startup: Optional[Callable[[], bool]] = None) -> type[BaseHTTPRequestHandler]:
    class _Handler(BaseHTTPRequestHandler):
        def log_message(self, fmt: str, *args: Any) -> None:  # noqa: A003
            return

        def _send(self, code: int, payload: dict[str, Any]) -> None:
            self._send_bytes(code, json.dumps(payload).encode("utf-8"), "application/json")

        def _send_bytes(self, code: int, body: bytes, content_type: str) -> None:
            self.send_response(code)
            self.send_header("Content-Type", content_type)
            self.send_header("Content-Length", str(len(body)))
            self.end_headers()
            self.wfile.write(body)

        def do_GET(self) -> None:  # noqa: N802
            path = self.path.split("?", 1)[0]
            if path in ("/healthz/live", "/livez"):
                self._send(200, {"status": "live", "name": name})
            elif path in ("/healthz/ready", "/healthz", "/health", "/readyz"):
                ok = True
                if ready is not None:
                    try:
                        ok = bool(ready())
                    except Exception:  # noqa: BLE001
                        ok = False
                self._send(200 if ok else 503, {"status": "ready" if ok else "not-ready", "name": name})
            elif path == "/metrics":
                try:
                    from prometheus_client import CONTENT_TYPE_LATEST, generate_latest  # noqa: PLC0415
                except Exception:  # noqa: BLE001
                    self._send(404, {"error": "metrics unavailable"})
                    return
                self._send_bytes(200, generate_latest(), CONTENT_TYPE_LATEST)
            elif path == "/healthz/startup":
                ok = True
                checker = startup or ready
                if checker is not None:
                    try:
                        ok = bool(checker())
                    except Exception:  # noqa: BLE001
                        ok = False
                self._send(200 if ok else 503, {"status": "started" if ok else "starting", "name": name})
            else:
                self._send(404, {"error": "not found"})

    return _Handler


def start_health_server(name: str = "runtime", ready: Optional[Callable[[], bool]] = None,
                        port: Optional[int] = None,
                        startup: Optional[Callable[[], bool]] = None) -> Optional[ThreadingHTTPServer]:
    """启动健康服务（后台线程）；端口 <=0 或启动失败则返回 None（不影响主流程）。"""
    if port is None:
        try:
            port = int(os.environ.get("MAAS_HEALTH_PORT", "8001"))
        except ValueError:
            port = 8001
    if port <= 0:
        return None
    try:
        server = ThreadingHTTPServer(("0.0.0.0", port), _make_handler(name, ready, startup))
    except OSError as ex:  # noqa: BLE001
        logger.warning("[HEALTH] start failed name=%s port=%s: %s", name, port, ex)
        return None
    threading.Thread(target=server.serve_forever, daemon=True, name="health").start()
    logger.info("[HEALTH] listening name=%s port=%s", name, port)
    return server
