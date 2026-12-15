# AI-MaaS - AI Model as a Service Platform
# Copyright (c) 2026 清如许 <solomonxu@163.com>
# SPDX-License-Identifier: Apache-2.0

"""OpenAI 兼容 HTTP 服务：/health 与 /v1/chat/completions，由 ChatRuntime 提供生成。"""

from __future__ import annotations

import json
import threading
import time
from http.server import BaseHTTPRequestHandler, ThreadingHTTPServer

from model_ollama_worker.runtime import ChatRuntime


class Activity:
    """推理端点活跃度：空闲 TTL 与在途请求保护。"""

    def __init__(self) -> None:
        self._lock = threading.Lock()
        self._inflight = 0
        self._last_active = time.time()

    def begin(self) -> None:
        with self._lock:
            self._inflight += 1
            self._last_active = time.time()

    def end(self) -> None:
        with self._lock:
            self._inflight = max(0, self._inflight - 1)
            self._last_active = time.time()

    @property
    def inflight(self) -> int:
        with self._lock:
            return self._inflight

    def idle_seconds(self) -> float:
        with self._lock:
            return max(0.0, time.time() - self._last_active)


def _make_handler(runtime: ChatRuntime, activity: Activity):
    class _Handler(BaseHTTPRequestHandler):
        def log_message(self, *args) -> None:  # noqa: ANN002 - 静默访问日志
            pass

        def do_GET(self) -> None:  # noqa: N802 - BaseHTTPRequestHandler 约定
            if self.path.startswith("/health"):
                self._json(200, {"status": "ok", "mode": runtime.health()})
            else:
                self._json(404, {"error": "not found"})

        def do_POST(self) -> None:  # noqa: N802 - BaseHTTPRequestHandler 约定
            length = int(self.headers.get("Content-Length", "0"))
            raw = self.rfile.read(length)
            if not (self.path.startswith("/v1/chat/completions")
                    or self.path.startswith("/v1/completions")):
                self._json(404, {"error": "not found"})
                return
            activity.begin()
            try:
                payload = json.loads(raw or b"{}")
                messages = payload.get("messages") or [
                    {"role": "user", "content": payload.get("prompt", "")}]
                if payload.get("stream"):
                    self._stream(runtime, messages, payload.get("model", "local"))
                    return
                content = runtime.generate(messages)
                self._json(200, {
                    "id": "chatcmpl-local", "object": "chat.completion", "created": 0,
                    "model": payload.get("model", "local"),
                    "choices": [{"index": 0, "finish_reason": "stop",
                                 "message": {"role": "assistant", "content": content}}],
                    "usage": {"prompt_tokens": 0, "completion_tokens": 0, "total_tokens": 0},
                })
            except Exception as exc:  # noqa: BLE001 - 推理异常返回 500
                self._json(500, {"error": str(exc)})
            finally:
                activity.end()

        def _stream(self, runtime: ChatRuntime, messages: list[dict], model: str) -> None:
            """OpenAI SSE 流：把 runtime.stream 的片段转换为 chat.completion.chunk。"""
            self.send_response(200)
            self.send_header("Content-Type", "text/event-stream; charset=utf-8")
            self.send_header("Cache-Control", "no-cache")
            self.send_header("Connection", "keep-alive")
            self.end_headers()
            upstream = runtime.stream(messages)
            try:
                for content in upstream:
                    chunk = {"id": "chatcmpl-local", "object": "chat.completion.chunk",
                             "created": 0, "model": model,
                             "choices": [{"index": 0, "delta": {"content": content},
                                          "finish_reason": None}]}
                    self.wfile.write(("data: " + json.dumps(chunk, ensure_ascii=False) + "\n\n").encode("utf-8"))
                    self.wfile.flush()
                final = {"id": "chatcmpl-local", "object": "chat.completion.chunk",
                         "created": 0, "model": model,
                         "choices": [{"index": 0, "delta": {}, "finish_reason": "stop"}]}
                self.wfile.write(("data: " + json.dumps(final, ensure_ascii=False) + "\n\n").encode("utf-8"))
                self.wfile.write(b"data: [DONE]\n\n")
                self.wfile.flush()
            except (BrokenPipeError, ConnectionResetError):
                return
            finally:
                # 客户端断开/完成时主动关闭上游生成器，触发 Ollama 流关闭。
                close = getattr(upstream, "close", None)
                if close is not None:
                    close()
                self.close_connection = True

        def _json(self, code: int, payload: dict) -> None:
            body = json.dumps(payload, ensure_ascii=False).encode("utf-8")
            self.send_response(code)
            self.send_header("Content-Type", "application/json")
            self.send_header("Content-Length", str(len(body)))
            self.end_headers()
            self.wfile.write(body)

    return _Handler


class OpenAIServer:
    """线程化 HTTP 服务，支持端口 0 自动分配。"""

    def __init__(self, runtime: ChatRuntime, port: int = 0,
                 activity: Activity | None = None) -> None:
        self._activity = activity or Activity()
        self._httpd = ThreadingHTTPServer(
            ("0.0.0.0", port), _make_handler(runtime, self._activity))
        self._thread: threading.Thread | None = None

    @property
    def inflight(self) -> int:
        return self._activity.inflight

    def idle_seconds(self) -> float:
        return self._activity.idle_seconds()

    @property
    def port(self) -> int:
        return self._httpd.server_address[1]

    def start(self) -> None:
        self._thread = threading.Thread(target=self._httpd.serve_forever, daemon=True)
        self._thread.start()

    def stop(self) -> None:
        self._httpd.shutdown()
        self._httpd.server_close()
