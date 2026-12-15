# AI-MaaS - AI Model as a Service Platform
# Copyright (c) 2026 清如许 <solomonxu@163.com>
# SPDX-License-Identifier: Apache-2.0

"""node-agent 消息处理器：注册/心跳/组件指令/日志。

与 connector 的约定（通过 hasattr 探测）：
- ``on_registered(connector)``：AUTH 成功后发送 NODE_AGENT_REGISTER
- ``on_heartbeat_tick(connector)``：心跳周期发送 NODE_AGENT_HEARTBEAT
- ``on_command(payload, connector)``：处理 NODE_CMD
"""

from __future__ import annotations

import logging
import os
from typing import Any

from maas_runtime.protocol import MessageType, RuntimeType

from node_agent import collector
from node_agent.docker_manager import DockerManager
from node_agent.job_runner import JobRunner
from node_agent.log_store import LogStore
from node_agent.settings import NodeAgentSettings
from node_agent.worker_metrics import collect_metrics

logger = logging.getLogger(__name__)


class NodeAgentHandler:
    """节点代理处理器。"""

    def __init__(self, settings: NodeAgentSettings, docker_manager: DockerManager,
                 log_store: LogStore, vendor: str = "") -> None:
        self._settings = settings
        self._docker = docker_manager
        self._logs = log_store
        self._vendor = vendor
        self._specs: dict[str, dict[str, Any]] = {}
        self._jobs = JobRunner(settings, vendor)

    # ---------- RuntimeTaskHandler 契约（节点代理不接任务） ----------
    async def on_assign(self, ctx: Any) -> None:  # noqa: ANN401
        logger.debug("node-agent ignores TASK_ASSIGN")

    async def on_cancel(self, task_id: str, reason: str) -> None:
        logger.debug("node-agent ignores TASK_CANCEL %s", task_id)

    def running_tasks(self) -> list[Any]:
        return []

    # ---------- 节点级 ----------
    async def on_registered(self, connector: Any) -> None:
        """AUTH 成功后注册节点（含环境与现有组件）。"""
        env = collector.collect_env(self._settings)
        components = self._current_components()
        await connector.send(MessageType.NODE_AGENT_REGISTER, payload={
            "hostname": collector.hostname(self._settings),
            "ipAddress": self._settings.ip_address or collector.host_ip(),
            "agentVersion": self._version(),
            "image": self._settings.agent_image,
            "imageDigest": self._normalized_digest(),
            "env": env,
            "capability": collector.collect_capability(self._settings, env),
            "components": components,
        })
        logger.info("[NODE AGENT REGISTER] nodeId=%s gpus=%s",
                    connector._config.node_id, len(env.get("gpus", [])))

    async def on_heartbeat_tick(self, connector: Any) -> None:
        """心跳：上报组件状态。"""
        env = collector.collect_env(self._settings)
        metrics = collect_metrics(self._docker, self._specs, env)
        await connector.send(MessageType.NODE_AGENT_HEARTBEAT, payload={
            "ts": None,
            "memFreeBytes": env.get("memFreeBytes"),
            "diskFreeBytes": env.get("diskFreeBytes"),
            "components": self._current_components(),
            "metrics": metrics,
        })

    async def on_command(self, payload: dict[str, Any], connector: Any) -> None:
        """处理 NODE_CMD：deploy/reconfigure/start/stop/restart/retry/upgrade/uninstall/inspect/stats/diagnose/log_tail/log_search/set_log_level/update_agent/run_job/prune。"""
        command = payload.get("command")
        command_id = payload.get("commandId")
        component_id = payload.get("componentId") or ""
        await connector.send(MessageType.NODE_CMD_ACK,
                             payload={"commandId": command_id, "accepted": True})
        ok = True
        message = "ok"
        log_lines: list[str] | None = None
        failed = False
        try:
            if command == "run_job":
                job_id = component_id or str(payload.get("jobId") or "")
                spec = payload.get("spec") or {}
                if not job_id:
                    ok, message, failed = False, "缺少 jobId", True
                elif not self._settings.docker_enabled:
                    ok, message, failed = False, "docker 未启用，无法运行作业", True
                else:
                    import asyncio
                    asyncio.get_running_loop().run_in_executor(None, self._jobs.run, str(job_id), spec)
                    message = "job started"
            elif command in ("deploy", "reconfigure"):
                spec = payload.get("spec") or {}
                spec["componentId"] = component_id
                self._specs[component_id] = spec
                if self._settings.docker_enabled:
                    self._docker.deploy(spec)
                message = "deployed" if command == "deploy" else "reconfigured"
            elif command in ("start", "stop", "restart", "uninstall"):
                if self._settings.docker_enabled:
                    getattr(self._docker, command)(component_id)
                if command == "uninstall":
                    self._specs.pop(component_id, None)
            elif command == "upgrade":
                spec = self._specs.get(component_id, {})
                spec["componentId"] = component_id
                if payload.get("image"):
                    spec["image"] = payload["image"]
                if payload.get("tag"):
                    spec["tag"] = payload["tag"]
                self._specs[component_id] = spec
                if self._settings.docker_enabled:
                    self._docker.deploy(spec)
            elif command == "exec":
                query = payload.get("query") or {}
                cmd_text = str(query.get("cmd") or "").strip()
                if not cmd_text:
                    ok, message, failed = False, "缺少命令", True
                elif not self._settings.docker_enabled:
                    ok, message, failed = False, "docker disabled", True
                else:
                    import json as _json
                    info = self._docker.exec_once(component_id, cmd_text,
                                                  int(payload.get("timeoutSeconds") or 15))
                    if info is None:
                        ok, message, failed = False, "容器不存在", True
                    else:
                        message = _json.dumps(info)
            elif command == "exec_start":
                query = payload.get("query") or {}
                info = self._docker.exec_start(component_id, str(query.get("cmd") or ""))
                if info is None:
                    ok, message, failed = False, "容器不存在或无法开启会话", True
                else:
                    import json as _json
                    message = _json.dumps(info)
            elif command == "exec_poll":
                query = payload.get("query") or {}
                import json as _json
                message = _json.dumps(self._docker.exec_poll(str(query.get("session") or "")))
            elif command == "exec_input":
                query = payload.get("query") or {}
                if not self._docker.exec_input(str(query.get("session") or ""), str(query.get("data") or "")):
                    ok, message, failed = False, "会话不可写", True
            elif command == "exec_resize":
                query = payload.get("query") or {}
                self._docker.exec_resize(str(query.get("session") or ""),
                                         int(query.get("rows") or 24), int(query.get("cols") or 80))
            elif command == "exec_close":
                query = payload.get("query") or {}
                self._docker.exec_close(str(query.get("session") or ""))
            elif command == "file_list":
                query = payload.get("query") or {}
                info = self._docker.list_dir(component_id, str(query.get("path") or "/"))
                if info is None:
                    ok, message, failed = False, "容器不存在", True
                else:
                    import json as _json
                    message = _json.dumps(info)
            elif command == "file_upload_begin":
                query = payload.get("query") or {}
                self._docker.file_upload_begin(str(query.get("session") or ""),
                                               str(query.get("name") or "file"),
                                               int(query.get("size") or 0))
                message = "upload started"
            elif command == "file_upload_chunk":
                query = payload.get("query") or {}
                received = self._docker.file_upload_chunk(str(query.get("session") or ""),
                                                          str(query.get("data") or ""))
                import json as _json
                message = _json.dumps({"received": received})
            elif command == "file_upload_end":
                query = payload.get("query") or {}
                import json as _json
                info = self._docker.file_upload_end(component_id, str(query.get("session") or ""),
                                                    str(query.get("path") or ""))
                message = _json.dumps(info)
            elif command == "file_upload_cancel":
                query = payload.get("query") or {}
                self._docker.file_session_close(str(query.get("session") or ""))
                message = "cancelled"
            elif command == "file_download_begin":
                query = payload.get("query") or {}
                import json as _json
                info = self._docker.file_download_begin(component_id, str(query.get("session") or ""),
                                                        str(query.get("path") or ""))
                message = _json.dumps(info)
            elif command == "file_download_chunk":
                query = payload.get("query") or {}
                import json as _json
                info = self._docker.file_download_chunk(str(query.get("session") or ""),
                                                        int(query.get("offset") or 0),
                                                        int(query.get("size") or 0))
                message = _json.dumps(info)
            elif command == "file_download_end":
                query = payload.get("query") or {}
                self._docker.file_session_close(str(query.get("session") or ""))
                message = "closed"
            elif command == "inspect":
                if self._settings.docker_enabled:
                    info = self._docker.inspect(component_id)
                    if info is None:
                        ok, message, failed = False, "容器不存在", True
                    else:
                        import json as _json
                        message = _json.dumps(info)
                else:
                    ok, message, failed = False, "docker disabled", True
            elif command == "stats":
                if self._settings.docker_enabled:
                    st = self._docker.stats(component_id)
                    if st is None:
                        ok, message, failed = False, "指标不可用", True
                    else:
                        import json as _json
                        message = _json.dumps(st)
                else:
                    ok, message, failed = False, "docker disabled", True
            elif command == "diagnose":
                if self._settings.docker_enabled:
                    import json as _json
                    detail = self._docker.diagnose(component_id, int(payload.get("tail") or 100))
                    message = _json.dumps(detail)
                else:
                    ok, message, failed = False, "docker disabled", True
            elif command == "retry":
                if not self._settings.docker_enabled:
                    ok, message, failed = False, "docker disabled", True
                elif self._docker.diagnose(component_id, tail=0).get("exists"):
                    self._docker.restart(component_id)
                    message = "restarted"
                else:
                    spec = self._specs.get(component_id)
                    if spec:
                        spec["componentId"] = component_id
                        self._docker.deploy(spec)
                        message = "redeployed"
                    else:
                        ok, message, failed = False, "容器不存在且本地无规格，请重新部署", True
            elif command == "prune":
                if self._settings.docker_enabled:
                    removed = self._docker.prune_managed(self._settings.component_prune_grace_s)
                    message = f"pruned {removed}"
                else:
                    message = "docker disabled"
            elif command == "log_tail":
                tail = int(payload.get("tail") or 200)
                log_lines = self._docker.logs(component_id, tail) if self._settings.docker_enabled else []
                if not log_lines:
                    log_lines = self._logs.tail(self._name(component_id), tail)
            elif command == "log_search":
                query = payload.get("query") or {}
                keyword = query.get("keyword")
                level = query.get("level")
                page = int(query.get("page") or 1)
                size = int(query.get("size") or 100)
                log_lines, _ = self._logs.search(self._name(component_id), keyword, level, page=page, size=size)
                if not log_lines and self._settings.docker_enabled:
                    docker_lines = self._docker.logs(component_id, 2000)
                    filtered = [ln for ln in docker_lines
                                if (not keyword or keyword.lower() in ln.lower())
                                and (not level or level.lower() in ln.lower())]
                    start = max(0, (page - 1) * size)
                    log_lines = filtered[start:start + size]
            elif command == "update_agent":
                image = payload.get("image") or self._settings.agent_image
                if not image:
                    ok, message, failed = False, "缺少目标镜像（MAAS_AGENT_IMAGE）", True
                elif not self._settings.docker_enabled:
                    ok, message, failed = False, "docker 未启用，无法自更新", True
                else:
                    self._docker.spawn_self_update(image)
                    message = "self-update started"
                    self._schedule_exit()
            elif command == "set_log_level":
                spec = self._specs.get(component_id)
                if spec is not None:
                    spec["logLevel"] = payload.get("level")
            else:
                ok, message = False, f"unsupported command: {command}"
        except Exception as ex:  # noqa: BLE001 - 指令执行失败回报
            msg = str(ex)
            if "HTTPS client" in msg or ("https" in msg and "http:" in msg):
                msg += ("｜该 HTTP registry 未被 Docker 信任：请在节点执行 "
                        "install-node-agent.sh --yes，或手动配置 insecure-registries 后重试")
            ok, message, failed = False, msg, True
            logger.warning("[NODE AGENT CMD] %s failed: %s", command, ex)

        status = self._component_status(component_id)
        if failed:
            status["status"] = "failed"
            status["errorMessage"] = message[:500]
        await connector.send(MessageType.COMPONENT_STATUS, payload=status)
        if log_lines is not None:
            await connector.send(MessageType.COMPONENT_LOG, payload={
                "componentId": component_id, "stream": "stdout", "lines": log_lines})
        await connector.send(MessageType.NODE_CMD_RESULT, payload={
            "commandId": command_id, "componentId": component_id, "command": command,
            "ok": ok, "message": message, "logLines": log_lines,
            "total": len(log_lines) if log_lines else None})

    def _schedule_exit(self) -> None:
        """稍后退出当前容器，交由 helper 替换（测试可覆盖）。"""
        import threading  # noqa: PLC0415
        threading.Timer(1.5, lambda: os._exit(0)).start()

    def _version(self) -> str:
        """版本：优先镜像 tag（忽略 @digest），否则 settings。"""
        image = str(self._settings.agent_image or "").split("@", 1)[0]
        last = image.rsplit("/", 1)[-1]
        if ":" in last:
            return last.rsplit(":", 1)[1]
        return self._settings.agent_version

    def _normalized_digest(self) -> str | None:
        """优先 env 摘要（去掉 repo@ 前缀），否则探测自身镜像。"""
        raw = self._settings.agent_image_digest
        if raw:
            return raw.split("@")[-1] if "@" in raw else (raw if raw.startswith("sha256:") else None)
        return self._detect_digest()

    def _detect_digest(self) -> str | None:
        """读取自身容器镜像摘要（RepoDigests[0] 或镜像 ID）。"""
        if not self._settings.docker_enabled:
            return None
        try:
            return self._docker.self_digest()
        except Exception:  # noqa: BLE001
            return None

    # ---------- 内部 ----------
    def _name(self, component_id: str) -> str:
        return (self._specs.get(component_id) or {}).get("name", component_id)

    def _component_status(self, component_id: str) -> dict[str, Any]:
        spec = self._specs.get(component_id, {})
        status, container_id = ("stopped", None)
        if self._settings.docker_enabled:
            status, container_id = self._docker.status(component_id)
        return {
            "componentId": component_id,
            "role": spec.get("role") or RuntimeType.UNKNOWN.value,
            "name": spec.get("name") or component_id,
            "status": status,
            "containerId": container_id,
            "image": spec.get("image"),
            "tag": spec.get("tag"),
            "logLevel": spec.get("logLevel"),
        }

    def _current_components(self) -> list[dict[str, Any]]:
        if not self._settings.docker_enabled:
            return []
        result = []
        for container in self._docker.list_managed():
            # 单容器状态采集失败不应影响整条心跳（逐条隔离）
            try:
                labels = container.labels or {}
                component_id = labels.get("maas.component_id", "")
                spec = self._specs.get(component_id, {})
                image = None
                tag = None
                tags = (container.image.tags or [])
                if tags:
                    # 兼容 image:tag@sha256:... 形式：心跳只上报 tag，digest 由控制面单独处理
                    ref = tags[0].split("@", 1)[0]
                    image = ref.rsplit(":", 1)[0]
                    tag = ref.rsplit(":", 1)[1] if ":" in ref.rsplit("/", 1)[-1] else None
                result.append({
                    "componentId": component_id,
                    "role": labels.get("maas.role") or spec.get("role") or RuntimeType.UNKNOWN.value,
                    "name": container.name,
                    "status": "running" if container.status == "running" else "stopped",
                    "containerId": container.id,
                    "image": image,
                    "tag": tag,
                })
            except Exception as ex:  # noqa: BLE001 - 单容器隔离
                logger.warning("[NODE AGENT] skip component in heartbeat: %s", ex)
        return result
