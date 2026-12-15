# AI-MaaS - AI Model as a Service Platform
# Copyright (c) 2026 清如许 <solomonxu@163.com>
# SPDX-License-Identifier: Apache-2.0

"""node-agent 作业日志行解析（复用公共 SDK）。"""

from node_agent import logparse


def test_classify_event_line():
    kind, value = logparse.classify('{"type":"progress","phase":"train","progress":30}')
    assert kind == "event"
    assert value["type"] == "progress" and value["progress"] == 30


def test_classify_plain_line():
    kind, value = logparse.classify("epoch 1/3 loss=1.2")
    assert kind == "log"
    assert value == "epoch 1/3 loss=1.2"


def test_to_task_available():
    name, payload = logparse.to_task({"type": "result", "status": "succeeded"})
    assert name == "TASK_RESULT" and payload["status"] == "succeeded"
