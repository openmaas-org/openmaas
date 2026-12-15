# AI-MaaS - AI Model as a Service Platform
# Copyright (c) 2026 清如许 <solomonxu@163.com>
# SPDX-License-Identifier: Apache-2.0

"""作业运行器：stdout 解析上报、exit code 兜底。"""

from __future__ import annotations

from node_agent.job_runner import JobRunner
from node_agent.settings import NodeAgentSettings


class FakeImages:
    def get(self, ref):
        return object()

    def pull(self, ref):  # pragma: no cover - 不应触发
        raise AssertionError("should not pull")


class FakeContainer:
    def __init__(self, lines, exit_code=0):
        self._lines = lines
        self._exit = exit_code

    def logs(self, stream=True, follow=True):
        for line in self._lines:
            yield (line + "\n").encode("utf-8")

    def wait(self):
        return {"StatusCode": self._exit}

    def remove(self, force=False):  # F5 清理
        self.removed = True


class FakeContainers:
    def __init__(self, container):
        self._container = container
        self.last_kwargs = None

    def run(self, **kwargs):
        self.last_kwargs = kwargs
        return self._container


class FakeClient:
    def __init__(self, container):
        self.images = FakeImages()
        self.containers = FakeContainers(container)


class FakeReporter:
    def __init__(self):
        self.events = []

    def post(self, job_id, event):
        self.events.append((job_id, event))

    def flush(self, job_id):
        pass


def _runner(container, reporter, spec=None):
    client = FakeClient(container)
    return JobRunner(NodeAgentSettings(vendor="none"), vendor="", reporter=reporter, client=client), client


def test_streams_events_and_result_event_prevents_fallback():
    reporter = FakeReporter()
    container = FakeContainer([
        '{"type":"progress","phase":"train","progress":10}',
        '{"type":"log","level":"INFO","message":"hi"}',
        '{"type":"result","status":"succeeded","outputUri":"s3://b/o"}',
    ])
    runner, _ = _runner(container, reporter)
    runner.run("7", {"image": "img", "tag": "1"})
    types = [e["type"] for _, e in reporter.events]
    assert types == ["progress", "log", "result"]
    assert all(job == "7" for job, _ in reporter.events)


def test_plain_lines_and_exit0_produce_log_and_succeeded():
    reporter = FakeReporter()
    container = FakeContainer(["epoch 1/2 loss=1.2"], exit_code=0)
    runner, _ = _runner(container, reporter)
    runner.run("9", {"image": "img", "tag": "1"})
    kinds = [e["type"] for _, e in reporter.events]
    assert kinds == ["log", "result"]
    assert reporter.events[-1][1]["status"] == "succeeded"


def test_nonzero_exit_without_result_reports_error():
    reporter = FakeReporter()
    container = FakeContainer([], exit_code=1)
    runner, _ = _runner(container, reporter)
    runner.run("11", {"image": "img", "tag": "1"})
    assert reporter.events[-1][1]["type"] == "error"
