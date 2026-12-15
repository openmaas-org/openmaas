# AI-MaaS - AI Model as a Service Platform
# Copyright (c) 2026 清如许 <solomonxu@163.com>
# SPDX-License-Identifier: Apache-2.0

import asyncio

from maas_runtime.protocol import MessageType

from node_agent.handler import NodeAgentHandler
from node_agent.log_store import LogStore
from node_agent.settings import NodeAgentSettings


class FakeConfig:
    node_id = "n1"


class FakeConnector:
    def __init__(self):
        self._config = FakeConfig()
        self.sent = []

    async def send(self, message_type, payload=None, task_id=None):
        self.sent.append((message_type, payload))

    def types(self):
        return [m.value for m, _ in self.sent]


class FakeDocker:
    def __init__(self):
        self.container_id = "cid-1"
        self.updated = None

    def self_digest(self):
        return "sha256:test"

    def logs(self, component_id, tail=200):
        return []

    def pull(self, image):
        return None

    def spawn_self_update(self, image, parent="maas-node-agent"):
        self.updated = image

    def deploy(self, spec):
        return self.container_id

    def start(self, component_id):
        return self.container_id

    def stop(self, component_id):
        return self.container_id

    def status(self, component_id):
        return "running", self.container_id

    def list_managed(self):
        return []


def _handler(tmp_path):
    settings = NodeAgentSettings(vendor="none", node_id="n1", log_dir=str(tmp_path),
                                 docker_enabled=True)
    return NodeAgentHandler(settings, FakeDocker(), LogStore(str(tmp_path)))


def test_register_and_heartbeat(tmp_path):
    handler = _handler(tmp_path)
    conn = FakeConnector()

    asyncio.run(handler.on_registered(conn))
    assert MessageType.NODE_AGENT_REGISTER in [m for m, _ in conn.sent]

    asyncio.run(handler.on_heartbeat_tick(conn))
    assert MessageType.NODE_AGENT_HEARTBEAT in [m for m, _ in conn.sent]


def test_deploy_command_round_trip(tmp_path):
    handler = _handler(tmp_path)
    conn = FakeConnector()

    payload = {"commandId": "cmd-1", "command": "deploy", "componentId": "9001",
               "spec": {"role": "model-server", "name": "infer-worker-1",
                        "image": "maas/model-server", "tag": "0.1.0",
                        "resources": {"gpuCount": 1}}}
    asyncio.run(handler.on_command(payload, conn))
    types = conn.types()
    assert "NODE_CMD_ACK" in types
    assert "COMPONENT_STATUS" in types
    assert "NODE_CMD_RESULT" in types
    result = next(p for m, p in conn.sent if m is MessageType.NODE_CMD_RESULT)
    assert result["ok"] is True


def test_update_agent_command(tmp_path):
    handler = _handler(tmp_path)
    handler._schedule_exit = lambda: None
    conn = FakeConnector()
    asyncio.run(handler.on_command(
        {"commandId": "c3", "command": "update_agent", "image": "reg/maas/node-agent:0.2.0"}, conn))
    assert handler._docker.updated == "reg/maas/node-agent:0.2.0"
    result = next(p for m, p in conn.sent if m is MessageType.NODE_CMD_RESULT)
    assert result["ok"] is True


def test_current_components_strips_digest_from_tag(tmp_path):
    class Image:
        tags = ["registry.example.com:15000/maas/imagegen-worker:rocm-0.1.11@sha256:abc"]

    class Container:
        labels = {"maas.component_id": "platform:imagegen-worker",
                  "maas.role": "imagegen-worker"}
        name = "maas-imagegen-worker"
        status = "running"
        id = "cid-imagegen"
        image = Image()

    handler = _handler(tmp_path)
    handler._docker.list_managed = lambda: [Container()]
    components = handler._current_components()
    assert components[0]["tag"] == "rocm-0.1.11"


def test_version_uses_tag_not_digest(tmp_path):
    settings = NodeAgentSettings(
        vendor="none", node_id="n1", log_dir=str(tmp_path), docker_enabled=True,
        agent_image="reg/maas/node-agent:0.4.34@sha256:deadbeef",
        agent_version="6db7e05e90fe1bb42b0998ea5f8197c4b4ff91cec1d0af5a8a103ab71a05d0dc")
    handler = NodeAgentHandler(settings, FakeDocker(), LogStore(str(tmp_path)))
    assert handler._version() == "0.4.34"


def test_log_tail_command(tmp_path):
    handler = _handler(tmp_path)
    conn = FakeConnector()
    handler._logs.append("infer-worker-1", "stdout", "hello")
    payload = {"commandId": "c2", "command": "log_tail", "componentId": "9001", "tail": 10}
    handler._specs["9001"] = {"name": "infer-worker-1"}
    asyncio.run(handler.on_command(payload, conn))
    assert "COMPONENT_LOG" in conn.types()
