# AI-MaaS - AI Model as a Service Platform
# Copyright (c) 2026 清如许 <solomonxu@163.com>
# SPDX-License-Identifier: Apache-2.0

"""常驻 HTTP 服务单测：三层健康探针 + OpenAI 兼容（dry-run 后端）。"""

from __future__ import annotations

import json
import urllib.error
import urllib.request
from contextlib import contextmanager

from inference_worker.backends.base import LoadRequest
from inference_worker.backends.dry_run_backend import DryRunBackend
from inference_worker.openai_server import OpenAIServer
from inference_worker.service import InferenceService
from inference_worker.state import WorkerState


def _service() -> InferenceService:
    backend = DryRunBackend()
    request = LoadRequest(base_local="/tmp/base", lora_local="/tmp/lora",
                          lora_name="demo-lora")
    backend.load(request)
    return InferenceService(backend, request, "dry-run", "cpu", "qwen-base")


def _post(url: str, body: dict) -> tuple[int, dict]:
    data = json.dumps(body).encode("utf-8")
    req = urllib.request.Request(url, data=data,
                                 headers={"Content-Type": "application/json"})
    with urllib.request.urlopen(req) as resp:  # noqa: S310 - 本地测试
        return resp.status, json.loads(resp.read())


def _post_stream(url: str, body: dict) -> str:
    data = json.dumps(body).encode("utf-8")
    req = urllib.request.Request(url, data=data,
                                 headers={"Content-Type": "application/json"})
    with urllib.request.urlopen(req) as resp:  # noqa: S310 - 本地测试
        return resp.read().decode("utf-8")


def _get(url: str) -> tuple[int, dict]:
    with urllib.request.urlopen(url) as resp:  # noqa: S310 - 本地测试
        return resp.status, json.loads(resp.read())


def _get_status(url: str) -> int:
    try:
        with urllib.request.urlopen(url) as resp:  # noqa: S310 - 本地测试
            return resp.status
    except urllib.error.HTTPError as err:
        return err.code


def test_health_probes_before_and_after_load() -> None:
    state = WorkerState()
    server = OpenAIServer(state, 0)
    server.start()
    base = f"http://127.0.0.1:{server.port}"
    try:
        # 未加载：live/startup 通过，ready 503，/v1/* 503
        assert _get_status(base + "/healthz/live") == 200
        assert _get_status(base + "/healthz/startup") == 200
        assert _get_status(base + "/healthz/ready") == 503
        assert _get_status(base + "/v1/models") == 503
        # 加载后：ready 200
        state.mark_loaded(_service(), "dry-run", "cpu")
        assert _get_status(base + "/healthz/ready") == 200
        code, body = _get(base + "/healthz/ready")
        assert body["modelLoaded"] is True and body["backend"] == "dry-run"
        # 卸载后回到 503
        state.mark_unloaded()
        assert _get_status(base + "/healthz/ready") == 503
    finally:
        server.stop()


def test_chat_and_management_endpoints() -> None:
    state = WorkerState()
    server = OpenAIServer(state, 0)
    server.start()
    state.mark_loaded(_service(), "dry-run", "cpu")
    base = f"http://127.0.0.1:{server.port}"
    try:
        code, body = _get(base + "/v1/models")
        ids = {m["id"] for m in body["data"]}
        assert "qwen-base" in ids and "demo-lora" in ids

        code, body = _post(base + "/v1/chat/completions",
                           {"model": "demo-lora", "messages": [{"role": "user", "content": "hi"}]})
        assert code == 200
        assert body["choices"][0]["message"]["content"]
        assert body["usage"]["total_tokens"] > 0

        code, body = _get(base + "/debug/loaded-adapters")
        assert body["data"][0]["name"] == "demo-lora"

        code, body = _post(base + "/admin/unload-lora", {})
        assert body["loaded"] == []
        code, body = _post(base + "/admin/load-lora",
                           {"loraPath": "/tmp/lora", "loraName": "demo-lora"})
        assert body["loaded"][0]["name"] == "demo-lora"
    finally:
        server.stop()

class FakeQos:
    """记录交互请求 demand。"""

    def __init__(self) -> None:
        self.calls: list[tuple] = []

    @contextmanager
    def hold(self, task_id: str, runtime_type: str, qos_class: str = "INTERACTIVE",
             *, scope=None, priority: int = 50, deadline_ms=None, reason="user-request"):
        self.calls.append((task_id, runtime_type, qos_class, scope, priority, deadline_ms, reason))
        yield object()


def test_chat_holds_interactive_demand() -> None:
    state = WorkerState()
    qos = FakeQos()
    server = OpenAIServer(state, 0, qos=qos)
    server.start()
    state.mark_loaded(_service(), "dry-run", "cpu")
    base = f"http://127.0.0.1:{server.port}"
    try:
        code, _ = _post(base + "/v1/chat/completions",
                        {"model": "demo-lora", "messages": [{"role": "user", "content": "hi"}]})
        assert code == 200
        assert len(qos.calls) == 1
        assert qos.calls[0][1] == "model-inference-worker"
        assert qos.calls[0][2] == "INTERACTIVE"
    finally:
        server.stop()


def test_chat_stream_returns_sse_chunks() -> None:
    state = WorkerState()
    server = OpenAIServer(state, 0)
    server.start()
    state.mark_loaded(_service(), "dry-run", "cpu")
    base = f"http://127.0.0.1:{server.port}"
    try:
        body = _post_stream(base + "/v1/chat/completions", {
            "model": "demo-lora",
            "messages": [{"role": "user", "content": "hello"}],
            "stream": True,
            "max_tokens": 16,
        })
        assert "data:" in body
        assert "[DONE]" in body
        assert '"delta"' in body
    finally:
        server.stop()
