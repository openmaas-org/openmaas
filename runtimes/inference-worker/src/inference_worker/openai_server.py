# AI-MaaS - AI Model as a Service Platform
# Copyright (c) 2026 清如许 <solomonxu@163.com>
# SPDX-License-Identifier: Apache-2.0

"""常驻 HTTP 服务：健康探针 + OpenAI 兼容 + 管理接口。

服务在容器启动时即监听（无需等模型加载），故：
- 健康探针始终可用（供 compose/k8s liveness/readiness/startup）；
- 模型未加载时 ``/v1/*`` 返回 503，避免把请求打到未就绪实例。

接口：
- GET  /healthz/live      基础存活
- GET  /healthz/ready     就绪（模型已加载）→ 200 / 503
- GET  /healthz/startup   启动宽限（关键依赖初始化）→ 200 / 503
- GET  /healthz           兼容旧探针（等同 ready）
- POST /v1/chat/completions（stream=true → SSE）
- POST /v1/completions
- GET  /v1/models
- GET  /debug/loaded-adapters
- POST /admin/load-lora
- POST /admin/unload-lora
"""

from __future__ import annotations

import json
import threading
import uuid
from contextlib import nullcontext
from http.server import BaseHTTPRequestHandler, ThreadingHTTPServer
from typing import Any

from maas_runtime.qos import QosClient, QosScope
from inference_worker.service import InferenceService
from inference_worker.state import WorkerState


def _make_handler(state: WorkerState, qos: QosClient | None = None,
                  scope: QosScope | None = None, priority: int = 10,
                  deadline_ms: int = 30000):
    class _Handler(BaseHTTPRequestHandler):
        def log_message(self, *args) -> None:  # noqa: ANN002 - 静默访问日志
            pass

        def do_GET(self) -> None:  # noqa: N802
            path = self.path.split("?", 1)[0]
            if path == "/healthz/live":
                self._json(200, state.live())
            elif path == "/healthz/startup":
                body = state.startup()
                self._json(200 if body["initialized"] else 503, body)
            elif path == "/healthz/ready" or path == "/healthz" or path == "/health":
                ready, detail = state.ready()
                self._json(200 if ready else 503, {"status": "ready" if ready else "not_ready", **detail})
            elif path == "/v1/models":
                service = self._require_service()
                if service is None:
                    return
                self._json(200, _models(service))
            elif path == "/debug/loaded-adapters":
                service = state.service
                self._json(200, {"data": service.loaded_adapters() if service else [],
                                 "modelLoaded": state.model_loaded})
            else:
                self._json(404, {"error": "not found"})

        def do_POST(self) -> None:  # noqa: N802
            payload = self._read_json()
            if payload is None:
                self._json(400, {"error": "invalid json"})
                return
            path = self.path.split("?", 1)[0]
            if path in ("/admin/load-lora", "/admin/unload-lora"):
                state.touch()
                self._manage(path, payload)
                return
            inference = path in ("/v1/chat/completions", "/v1/completions")
            if inference:
                state.request_started()
            try:
                with self._qos_context() if inference else nullcontext():
                    service = self._require_service()
                    if service is None:
                        return
                    if path == "/v1/chat/completions":
                        self._chat(service, payload)
                    elif path == "/v1/completions":
                        self._complete(service, payload)
                    else:
                        self._json(404, {"error": "not found"})
            except Exception as exc:  # noqa: BLE001 - 推理异常返回 500
                self._json(500, {"error": str(exc)})
            finally:
                if inference:
                    state.request_finished()

        # ---------- 管理 ----------
        def _manage(self, path: str, payload: dict[str, Any]) -> None:
            service = self._require_service()
            if service is None:
                return
            try:
                if path == "/admin/load-lora":
                    service.load_lora(payload.get("loraPath", ""), payload.get("loraName", "lora"))
                    self._json(200, {"loaded": service.loaded_adapters()})
                else:
                    service.unload_lora()
                    self._json(200, {"loaded": []})
            except Exception as exc:  # noqa: BLE001
                self._json(500, {"error": str(exc)})

        def _qos_context(self):
            """交互推理请求期间持有 demand；失败由 QosClient fail-open。"""
            if qos is None:
                return nullcontext()
            return qos.hold(
                f"inference:request:{uuid.uuid4().hex}", "model-inference-worker",
                scope=scope, priority=priority, deadline_ms=deadline_ms,
                reason="user-request")

        def _require_service(self) -> InferenceService | None:
            service = state.service
            if service is None:
                self._json(503, {"error": "model not loaded"})
            return service

        # ---------- OpenAI 兼容 ----------
        def _chat(self, service: InferenceService, payload: dict[str, Any]) -> None:
            messages = payload.get("messages") or [
                {"role": "user", "content": payload.get("prompt", "")}]
            if payload.get("stream"):
                self._stream_chat(service, messages, payload)
                return
            result = service.chat(messages, model=payload.get("model"),
                                  max_tokens=int(payload.get("max_tokens", 256)),
                                  temperature=float(payload.get("temperature", 0.7)))
            self._json(200, {
                "id": "chatcmpl-local", "object": "chat.completion", "created": _now(),
                "model": payload.get("model") or service.model_id,
                "choices": [{"index": 0, "finish_reason": result.finish_reason,
                             "message": {"role": "assistant", "content": result.text}}],
                "usage": _usage(result),
            })

        def _stream_chat(self, service: InferenceService,
                         messages: list[dict[str, Any]], payload: dict[str, Any]) -> None:
            """逐 token 推送 OpenAI SSE；失败时发送 error 事件。"""
            self.send_response(200)
            self.send_header("Content-Type", "text/event-stream; charset=utf-8")
            self.send_header("Cache-Control", "no-cache")
            self.end_headers()
            generator = service.stream_chat(
                messages, model=payload.get("model"),
                max_tokens=int(payload.get("max_tokens", 256)),
                temperature=float(payload.get("temperature", 0.7)))
            try:
                for chunk in generator:
                    choice: dict[str, Any] = {
                        "index": 0,
                        "delta": {"content": chunk.text},
                    }
                    if chunk.finished:
                        choice["finish_reason"] = chunk.finish_reason or "stop"
                    event: dict[str, Any] = {"choices": [choice]}
                    if chunk.finished and (chunk.prompt_tokens or chunk.completion_tokens):
                        event["usage"] = {
                            "prompt_tokens": chunk.prompt_tokens,
                            "completion_tokens": chunk.completion_tokens,
                            "total_tokens": chunk.prompt_tokens + chunk.completion_tokens,
                        }
                    data = json.dumps(event, ensure_ascii=False)
                    self.wfile.write(f"data: {data}\n\n".encode("utf-8"))
                    self.wfile.flush()
                self.wfile.write(b"data: [DONE]\n\n")
                self.wfile.flush()
            except (BrokenPipeError, ConnectionResetError):
                pass
            except Exception as exc:  # noqa: BLE001 - 已开始流式，只能发 error 事件
                try:
                    self.wfile.write(
                        f"event: error\ndata: {json.dumps({'error': str(exc)})}\n\n"
                        .encode("utf-8"))
                    self.wfile.flush()
                except Exception:  # noqa: BLE001 - 客户端已断开
                    pass
            finally:
                generator.close()

        def _complete(self, service: InferenceService, payload: dict[str, Any]) -> None:
            result = service.complete(payload.get("prompt", ""), model=payload.get("model"),
                                      max_tokens=int(payload.get("max_tokens", 256)),
                                      temperature=float(payload.get("temperature", 0.7)))
            if payload.get("stream"):
                self._stream(result)
                return
            self._json(200, {
                "id": "cmpl-local", "object": "text_completion", "created": _now(),
                "model": payload.get("model") or service.model_id,
                "choices": [{"index": 0, "text": result.text,
                             "finish_reason": result.finish_reason}],
                "usage": _usage(result),
            })

        def _stream(self, result: Any) -> None:
            self.send_response(200)
            self.send_header("Content-Type", "text/event-stream; charset=utf-8")
            self.send_header("Cache-Control", "no-cache")
            self.end_headers()
            for piece in _chunks(result.text):
                data = json.dumps({"choices": [{"delta": {"content": piece}}]},
                                  ensure_ascii=False)
                self.wfile.write(f"data: {data}\n\n".encode("utf-8"))
                self.wfile.flush()
            self.wfile.write(b"data: [DONE]\n\n")
            self.wfile.flush()

        def _read_json(self) -> dict[str, Any] | None:
            length = int(self.headers.get("Content-Length", "0"))
            raw = self.rfile.read(length)
            try:
                return json.loads(raw or b"{}")
            except ValueError:
                return None

        def _json(self, code: int, payload: dict[str, Any]) -> None:
            body = json.dumps(payload, ensure_ascii=False).encode("utf-8")
            self.send_response(code)
            self.send_header("Content-Type", "application/json")
            self.send_header("Content-Length", str(len(body)))
            self.end_headers()
            self.wfile.write(body)

    return _Handler


class OpenAIServer:
    """常驻线程化 HTTP 服务（健康探针 + OpenAI 兼容），端口 0 自动分配。"""

    def __init__(self, state: WorkerState, port: int = 0,
                 qos: QosClient | None = None, scope: QosScope | None = None,
                 priority: int = 10, deadline_ms: int = 30000) -> None:
        self._state = state
        self._httpd = ThreadingHTTPServer(
            ("0.0.0.0", port), _make_handler(state, qos, scope, priority, deadline_ms))
        self._thread: threading.Thread | None = None

    @property
    def state(self) -> WorkerState:
        return self._state

    @property
    def port(self) -> int:
        return self._httpd.server_address[1]

    def start(self) -> None:
        self._state.mark_initialized()
        self._thread = threading.Thread(target=self._httpd.serve_forever, daemon=True)
        self._thread.start()

    def stop(self) -> None:
        self._httpd.shutdown()
        self._httpd.server_close()


def _models(service: InferenceService) -> dict[str, Any]:
    data = [{"id": service.model_id, "object": "model", "owned_by": "maas"}]
    for adapter in service.loaded_adapters():
        if adapter.get("name"):
            data.append({"id": adapter["name"], "object": "model",
                         "owned_by": "maas", "parent": service.model_id})
    return {"object": "list", "data": data}


def _usage(result: Any) -> dict[str, int]:
    return {"prompt_tokens": result.prompt_tokens,
            "completion_tokens": result.completion_tokens,
            "total_tokens": result.prompt_tokens + result.completion_tokens}


def _chunks(text: str) -> list[str]:
    """按空白切分模拟流式；无空白则整段返回。"""
    parts = [p for p in text.split(" ") if p]
    return [p + " " for p in parts] if parts else [text]


def _now() -> int:
    import time

    return int(time.time())
