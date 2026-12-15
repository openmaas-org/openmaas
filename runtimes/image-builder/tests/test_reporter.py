# AI-MaaS - AI Model as a Service Platform
# Copyright (c) 2026 清如许 <solomonxu@163.com>
# SPDX-License-Identifier: Apache-2.0

import json
import urllib.error
import urllib.request

import pytest

from image_builder.client import EventDeliveryError, ImageServiceClient
from image_builder.reporter import EventReporter


class _Resp:
    def read(self):
        return b"{}"


def _client(retries=3):
    # backoff=0 使测试无需等待
    return ImageServiceClient("http://svc", "tok", "node-1", event_retries=retries,
                              event_backoff_ms=0, event_max_backoff_ms=0)


def test_post_event_retries_then_succeeds(monkeypatch):
    calls = {"n": 0}

    def fake(req, timeout=10):
        calls["n"] += 1
        if calls["n"] < 3:
            raise urllib.error.URLError("boom")
        return _Resp()

    monkeypatch.setattr(urllib.request, "urlopen", fake)
    _client().post_event("7", {"type": "progress"})
    assert calls["n"] == 3


def test_post_event_4xx_not_retried(monkeypatch):
    calls = {"n": 0}

    def fake(req, timeout=10):
        calls["n"] += 1
        raise urllib.error.HTTPError(req.full_url, 400, "bad", {}, None)

    monkeypatch.setattr(urllib.request, "urlopen", fake)
    with pytest.raises(EventDeliveryError) as err:
        _client().post_event("7", {"type": "progress"})
    assert err.value.retryable is False
    assert calls["n"] == 1


def test_post_event_5xx_retried_then_raises(monkeypatch):
    calls = {"n": 0}

    def fake(req, timeout=10):
        calls["n"] += 1
        raise urllib.error.HTTPError(req.full_url, 503, "unavailable", {}, None)

    monkeypatch.setattr(urllib.request, "urlopen", fake)
    with pytest.raises(EventDeliveryError) as err:
        _client(retries=2).post_event("7", {"type": "result"})
    assert err.value.retryable is True
    assert calls["n"] == 2


def test_emit_spools_durable_and_flush_delivers(monkeypatch, tmp_path):
    monkeypatch.setattr(urllib.request, "urlopen", _raise)
    reporter = EventReporter(_client(retries=1), str(tmp_path))

    reporter.emit("7", "result", {"status": "succeeded", "image": {}})
    files = list(tmp_path.glob("*.json"))
    assert len(files) == 1
    body = json.loads(files[0].read_text(encoding="utf-8"))
    assert body["buildId"] == "7"
    assert body["event"]["type"] == "result"

    monkeypatch.setattr(urllib.request, "urlopen", lambda req, timeout=10: _Resp())
    assert reporter.flush() == 1
    assert list(tmp_path.glob("*.json")) == []


def test_emit_non_durable_failure_not_spooled(monkeypatch, tmp_path):
    monkeypatch.setattr(urllib.request, "urlopen", _raise)
    reporter = EventReporter(_client(retries=1), str(tmp_path))
    reporter.emit("7", "progress", {"phase": "prepare"})
    assert list(tmp_path.glob("*.json")) == []


def test_flush_defers_when_service_unreachable(monkeypatch, tmp_path):
    monkeypatch.setattr(urllib.request, "urlopen", _raise)
    reporter = EventReporter(_client(retries=1), str(tmp_path))
    reporter.emit("7", "error", {"code": "BUILD_FAILED", "message": "x"})
    assert len(list(tmp_path.glob("*.json"))) == 1
    assert reporter.flush() == 0
    assert len(list(tmp_path.glob("*.json"))) == 1


def _raise(req, timeout=10):
    raise urllib.error.URLError("down")
