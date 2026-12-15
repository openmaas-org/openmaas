# AI-MaaS - AI Model as a Service Platform
# Copyright (c) 2026 清如许 <solomonxu@163.com>
# SPDX-License-Identifier: Apache-2.0

"""RuntimeConnector：连接 / 重连 / 心跳 / AUTH / NODE_REGISTER / 收发 / 任务分发。

四个运行时组件复用本类，只需实现 :class:`RuntimeTaskHandler` 的
``on_assign`` / ``on_cancel`` / ``running_tasks``；协议模型见
``maas_runtime.protocol``，与 ``docs/protocol/ws-message-schema.json`` 对齐。
"""

from __future__ import annotations

import asyncio
import random
import logging
import uuid
from dataclasses import dataclass
from typing import Any, Protocol

from pydantic import ValidationError

from maas_runtime.config import RuntimeConfig
from maas_runtime.protocol import (
    ErrorCode,
    ErrorInfo,
    GpuInfo,
    MessageType,
    RunningTask,
    RuntimeType,
    WsEnvelope,
    WsPayloads,
    validate_message,
)

logger = logging.getLogger(__name__)

# 指数退避：1s -> 2s -> ... -> 30s
_BACKOFF_BASE = 1.0
_BACKOFF_MAX = 30.0

# 组件版本随 SDK 发布；不直接 import 包内 __version__，避免与 __init__ 形成循环导入
_COMPONENT_VERSION = "0.1.0"

# 拉取/压缩等 CPU 组件无 GPU 能力，注册时统一上报 none
_GPU_NONE = GpuInfo(gpuType="none", gpuCount=0, gpuMemMb=0)


@dataclass(frozen=True)
class TaskContext:
    """一次任务下发的上下文；handler 据此上报 ACK / 进度 / 结果。

    :param task_id:        任务 ID（即 Java 侧 model_pull_task.id）
    :param component:      目标运行时类型（model-puller 等）
    :param spec:           组件专属规格（如 pullSpec）
    :param timeout_seconds:任务总超时秒数
    :param trace_id:       链路追踪 ID，可空
    :param tenant_id:      任务所属租户；用于事件归属
    """

    task_id: str
    component: RuntimeType
    spec: dict[str, Any]
    timeout_seconds: int
    trace_id: str | None = None
    tenant_id: int = 0


class RuntimeTaskHandler(Protocol):
    """运行时组件的任务处理器契约。"""

    async def on_assign(self, ctx: TaskContext) -> None:
        """受理并异步执行任务；是否回复 TASK_ACK 由实现决定。"""
        ...

    async def on_cancel(self, task_id: str, reason: str) -> None:
        """取消在途任务；实现应尽快中止并回收资源。"""
        ...

    def running_tasks(self) -> list[RunningTask]:
        """返回在途任务快照，用于 NODE_REGISTER 重连对账。"""
        ...


class RuntimeConnector:
    """管理到 Java runtime-hub 的 WS 长连接。"""

    def __init__(self, config: RuntimeConfig) -> None:
        self._config = config
        self._ws: Any = None
        self._running = False
        self._handlers: dict[RuntimeType, RuntimeTaskHandler] = {}
        # 进程启动标识：worker 重启后服务端据此进入自动恢复
        self._boot_id = str(uuid.uuid4())
        # 心跳间隔默认取配置，收到 AUTH_ACK 后以服务端下发值为准
        self._heartbeat_interval = config.heartbeat_interval_seconds
        # 鉴权连接状态事件（供节点级上报，如 gpu-agent 的周期采集）
        self._auth_event = asyncio.Event()
        # 串行化发送：避免下载进度与心跳并发写帧导致服务端 1002 协议错误
        self._send_lock = asyncio.Lock()
        # 当前任务租约令牌：控制面下发，TASK_ACK/PROGRESS/RESULT 自动回传
        self._lease_tokens: dict[str, str] = {}
        # 连接世代号：发送时校验，丢弃过期连接的写入（避免重连竞态）
        self._ws_gen = 0
        self._proto_error_count = 0
        # 本次重连尝试是否已成功建立 WS 连接（用于退避策略：握手成功即快速重试）
        self._handshake_ok = False
        # 运行时能力提供者（可选）：返回 protocol.RuntimeCapabilities
        self._capabilities_provider = None

    def register_handler(self, runtime_type: RuntimeType, handler: RuntimeTaskHandler) -> None:
        """注册某运行时类型的任务处理器。"""
        self._handlers[runtime_type] = handler

    async def wait_authenticated(self) -> None:
        """等待当前连接鉴权成功（断线后事件会被清除）。"""
        await self._auth_event.wait()

    def is_authenticated(self) -> bool:
        """当前连接是否已鉴权。"""
        return self._auth_event.is_set()

    async def send(self, message_type: MessageType, payload: dict[str, Any] | None = None,
                   task_id: str | None = None) -> None:
        """发送任意上行消息（节点级/自定义消息类型使用）。"""
        if not self._auth_event.is_set():
            raise RuntimeError("not authenticated")
        await self._send(self._envelope(message_type, task_id=task_id, payload=payload))

    async def run_forever(self) -> None:
        """连接并服务，断线后重连，直到 :meth:`stop`。

        退避策略：**握手失败**（网关/服务未就绪，连不上）才指数退避；
        **握手成功后被关闭**（如上游/下游重启瞬间的 1002）视为链路可用，快速重试，
        避免首连因指数退避累加而等待数十秒。
        """
        self._running = True
        backoff = _BACKOFF_BASE
        while self._running:
            self._handshake_ok = False
            try:
                await self._connect_and_serve()
                backoff = _BACKOFF_BASE
            except Exception as exc:  # noqa: BLE001 - 顶层重连
                if self._handshake_ok:
                    # 已建立 WS 连接（含被立即 1002 关闭）：快速重试，不累加退避
                    backoff = _BACKOFF_BASE
                delay = backoff + random.uniform(0, backoff * 0.3)
                if "1002" in str(exc) or "protocol error" in str(exc).lower():
                    self._proto_error_count += 1
                    # 协议错误降噪：首个告警，其后 debug
                    (logger.warning if self._proto_error_count == 1 else logger.debug)(
                        "connection protocol error: %s; reconnecting in %.1fs (count=%s)",
                        exc, delay, self._proto_error_count)
                else:
                    self._proto_error_count = 0
                    logger.warning("connection lost: %s; reconnecting in %.1fs", exc, delay)
                await asyncio.sleep(delay)
                if not self._handshake_ok:
                    backoff = min(backoff * 2, _BACKOFF_MAX)

    async def _connect_and_serve(self) -> None:
        import websockets  # 延迟导入，避免测试/无依赖环境失败

        # compression=None：避免经网关代理时的 permessage-deflate 协商问题（曾导致 1002 协议错误）
        async with websockets.connect(self._config.hub_url, compression=None) as ws:
            # 握手成功：标记链路可用，供 run_forever 决定快速重试
            self._handshake_ok = True
            # 连接建立/替换在锁内，避免与并发发送竞态
            async with self._send_lock:
                self._ws = ws
                self._ws_gen += 1
            await self._send_auth()
            heartbeat = asyncio.create_task(self._heartbeat_loop())
            try:
                async for raw in ws:
                    await self._on_message(raw)
            finally:
                heartbeat.cancel()
                self._auth_event.clear()
                async with self._send_lock:
                    self._ws = None

    async def _send_auth(self) -> None:
        await self._send(self._envelope(
            MessageType.AUTH,
            payload=WsPayloads.Auth(token=self._config.bootstrap_token).model_dump()))

    async def _heartbeat_loop(self) -> None:
        while True:
            await asyncio.sleep(self._heartbeat_interval)
            logger.debug("[%s HEARTBEAT] nodeId=%s timestamp=%s",
                         self._tag, self._config.node_id, _now_ms())
            handler = self._handler()
            if handler is not None and hasattr(handler, "on_heartbeat_tick"):
                # node-agent 等节点级代理：自定义心跳（NODE_AGENT_HEARTBEAT）
                try:
                    await handler.on_heartbeat_tick(self)
                except Exception as ex:  # noqa: BLE001 - 心跳失败不中断连接
                    logger.warning("[%s HEARTBEAT] handler tick failed: %s", self._tag, ex)
                continue
            await self._send(self._envelope(MessageType.PING))
            await self._send_node_status()

    async def _send_node_status(self) -> None:
        """上报节点状态与 GPU 任务占用（handler 可选实现 node_status_tasks）。"""
        handler = self._handler()
        tasks = []
        if handler is not None and hasattr(handler, "node_status_tasks"):
            try:
                tasks = handler.node_status_tasks()
            except Exception as ex:  # noqa: BLE001 - 上报失败不影响心跳
                logger.warning("[%s NODE STATUS] collect tasks failed: %s", self._tag, ex)
        payload = WsPayloads.NodeStatus(status=("busy" if tasks else "online"), tasks=tasks)
        await self._send(self._envelope(MessageType.NODE_STATUS, payload=payload.model_dump()))

    async def _on_message(self, raw: str | bytes) -> None:
        """解析并分发入站消息；非法消息丢弃并告警，避免连接被毒帧拖垮。"""
        try:
            envelope = validate_message(_decode(raw))
        except (ValidationError, ValueError) as exc:
            logger.warning("invalid message dropped: %s", exc)
            return
        except Exception as exc:  # noqa: BLE001 - 任何解析异常都不得拖垮连接
            logger.warning("unexpected message error dropped: %s", exc)
            return
        if envelope.type is MessageType.AUTH_ACK:
            await self._on_auth_ack(envelope)
        elif envelope.type is MessageType.TASK_ASSIGN:
            await self._on_task_assign(envelope)
        elif envelope.type is MessageType.TASK_CANCEL:
            await self._on_task_cancel(envelope)
        elif envelope.type is MessageType.CONFIG_UPDATE:
            await self._on_config_update(envelope)
        elif envelope.type is MessageType.NODE_CMD:
            await self._on_node_cmd(envelope)
        elif envelope.type is MessageType.PING:
            await self._send(self._envelope(MessageType.PONG))
        elif envelope.type is MessageType.GPU_REPORT_ACK:
            await self._on_gpu_report_ack(envelope)
        elif envelope.type is MessageType.GPU_KILL_PROCESS:
            await self._on_gpu_kill_process(envelope)
        else:
            logger.debug("ignored message: %s", envelope.type.value)

    async def _on_gpu_kill_process(self, envelope: WsEnvelope) -> None:
        """GPU_KILL_PROCESS：转交 handler.on_gpu_kill（可选实现）。"""
        handler = self._handler()
        if handler is not None and hasattr(handler, "on_gpu_kill"):
            await handler.on_gpu_kill(envelope.payload or {}, self)
        else:
            logger.warning("GPU_KILL_PROCESS ignored (handler unsupported)")

    async def _on_gpu_report_ack(self, envelope: WsEnvelope) -> None:
        """GPU_REPORT 确认：转交 handler 清理发送缓冲（handler 可选实现）。"""
        handler = self._handler()
        if handler is not None and hasattr(handler, "on_gpu_report_ack"):
            payload = envelope.payload or {}
            await handler.on_gpu_report_ack(int(payload.get("seq", 0)))

    async def _on_config_update(self, envelope: WsEnvelope) -> None:
        """节点级控制指令（如手动保存检查点）转交 handler.on_config。"""
        handler = self._handlers.get(envelope.runtimeType)
        params = (envelope.payload or {}).get("params") if envelope.payload else {}
        if handler is not None and hasattr(handler, "on_config"):
            await handler.on_config(params)
        else:
            logger.debug("ignored CONFIG_UPDATE for runtimeType=%s", envelope.runtimeType)

    async def _on_auth_ack(self, envelope: WsEnvelope) -> None:
        """鉴权成功后按服务端心跳间隔运行，并上报 NODE_REGISTER 以便对账。"""
        assert envelope.payload is not None
        ack = WsPayloads.AuthAck.model_validate(envelope.payload)
        if not ack.ok:
            raise RuntimeError(f"AUTH rejected: {ack.reason or 'unknown'}")
        self._heartbeat_interval = ack.heartbeatIntervalSeconds
        # 版本协商：若控制面未声明支持本运行时类型，仅告警（控制面未知类型亦容忍，不影响运行）
        supported = getattr(ack, "supportedRuntimeTypes", None)
        if supported and self._runtime_type.value not in supported:
            logger.warning("control plane does not list runtimeType=%s (supported=%s); continuing",
                           self._runtime_type.value, supported)
        # 鉴权成功（连接稳定）：重置协议错误计数，使后续断线可再次告警
        self._proto_error_count = 0
        self._auth_event.set()
        handler = self._handler()
        if handler is not None and hasattr(handler, "on_registered"):
            # node-agent 等节点级代理：自定义注册（NODE_AGENT_REGISTER）
            await handler.on_registered(self)
        else:
            await self._send_node_register()

    def set_capabilities_provider(self, provider) -> None:
        """设置运行时能力提供者（返回 protocol.RuntimeCapabilities）。"""
        self._capabilities_provider = provider

    async def refresh_capabilities(self) -> None:
        """已鉴权时重新上报 NODE_REGISTER，刷新能力与驻留状态。"""
        if self._auth_event.is_set():
            await self._send_node_register()

    async def _send_node_register(self) -> None:
        handler = self._handler()
        running = handler.running_tasks() if handler is not None else []
        capabilities = self._capabilities_provider() if self._capabilities_provider else None
        payload = WsPayloads.NodeRegister(
            capabilities=_GPU_NONE, version=_COMPONENT_VERSION, bootId=self._boot_id,
            runningTasks=running, runtimeCapabilities=capabilities)
        logger.info("[%s REGISTER] nodeId=%s tenantId=%s runningTasks=%s capabilities=%s",
                    self._tag, self._config.node_id, self._config.tenant_id,
                    len(running), payload.capabilities.model_dump())
        await self._send(self._envelope(MessageType.NODE_REGISTER, payload=payload.model_dump()))

    async def _on_task_assign(self, envelope: WsEnvelope) -> None:
        assert envelope.payload is not None
        assign = WsPayloads.TaskAssign.model_validate(envelope.payload)
        handler = self._handlers.get(assign.component)
        if handler is None:
            await self.report_error(envelope.taskId, ErrorCode.RUNTIME_TYPE_MISMATCH,
                                    f"no handler for {assign.component.value}")
            return
        if not envelope.taskId:
            logger.warning("TASK_ASSIGN without taskId ignored")
            return
        if assign.leaseToken:
            self._lease_tokens[envelope.taskId] = assign.leaseToken
        ctx = TaskContext(task_id=envelope.taskId, component=assign.component, spec=assign.spec,
                          timeout_seconds=assign.timeoutSeconds, trace_id=envelope.traceId,
                          tenant_id=envelope.tenantId)
        await handler.on_assign(ctx)

    async def _on_node_cmd(self, envelope: WsEnvelope) -> None:
        """节点编排指令（NODE_CMD）转交 handler.on_command。"""
        handler = self._handlers.get(envelope.runtimeType) or self._handler()
        payload = envelope.payload or {}
        if handler is not None and hasattr(handler, "on_command"):
            await handler.on_command(payload, self)
        else:
            logger.debug("ignored NODE_CMD for runtimeType=%s", envelope.runtimeType)

    async def _on_task_cancel(self, envelope: WsEnvelope) -> None:
        assert envelope.payload is not None
        cancel = WsPayloads.TaskCancel.model_validate(envelope.payload)
        handler = self._handler()
        if handler is not None and envelope.taskId:
            await handler.on_cancel(envelope.taskId, cancel.reason)

    async def report_ack(self, task_id: str | None, accepted: bool, reason: str | None = None) -> None:
        await self._send_task_message(MessageType.TASK_ACK, task_id,
                                      WsPayloads.TaskAck(accepted=accepted, reason=reason,
                                                         leaseToken=self._lease_token(task_id)))

    async def report_progress(self, task_id: str | None, phase: str, progress: int, *,
                              step: int | None = None, total_steps: int | None = None,
                              metrics: dict[str, Any] | None = None,
                              eta_seconds: int | None = None) -> None:
        await self._send_task_message(
            MessageType.TASK_PROGRESS, task_id,
            WsPayloads.TaskProgress(phase=phase, progress=progress, step=step,
                                    totalSteps=total_steps, metrics=metrics,
                                    etaSeconds=eta_seconds,
                                    leaseToken=self._lease_token(task_id)))

    async def report_snapshot(self, task_id: str | None, *, step: int, total_steps: int,
                              bucket: str, key: str, checksum: str | None = None,
                              size_bytes: int | None = None) -> None:
        """上报过程快照元数据；图片已由 worker 上传 MinIO。"""
        await self._send_task_message(
            MessageType.TASK_SNAPSHOT, task_id,
            WsPayloads.TaskSnapshot(step=step, totalSteps=total_steps, bucket=bucket,
                                    key=key, checksum=checksum, sizeBytes=size_bytes))

    async def report_result(self, task_id: str | None, status: str, *,
                            output_uri: str | None = None, checksum: str | None = None,
                            size_bytes: int | None = None,
                            metrics: dict[str, Any] | None = None,
                            duration_ms: int | None = None,
                            dry_run: bool | None = None) -> None:
        """上报终态结果；status 仅用 succeeded / cancelled（失败走 report_error）。"""
        token = self._lease_token(task_id)
        try:
            await self._send_task_message(
                MessageType.TASK_RESULT, task_id,
                WsPayloads.TaskResult(status=status, outputUri=output_uri, checksum=checksum,
                                      sizeBytes=size_bytes, metrics=metrics,
                                      durationMs=duration_ms, dryRun=dry_run,
                                      leaseToken=token))
        finally:
            self._lease_tokens.pop(task_id or "", None)

    async def report_error(self, task_id: str | None, code: ErrorCode, message: str,
                           detail: str | None = None) -> None:
        await self._send_task_message(
            MessageType.TASK_ERROR, task_id,
            ErrorInfo(code=code, message=message, detail=detail, retryable=code.retryable,
                      leaseToken=self._lease_token(task_id)))

    async def report_log(self, task_id: str | None, level: str, message: str,
                         seq: int | None = None) -> None:
        await self._send_task_message(
            MessageType.TASK_LOG, task_id,
            WsPayloads.TaskLog(level=level, message=message, seq=seq))

    def _lease_token(self, task_id: str | None) -> str | None:
        return self._lease_tokens.get(task_id or "")

    async def _send_task_message(self, message_type: MessageType, task_id: str | None,
                                 payload: Any) -> None:
        await self._send(self._envelope(message_type, task_id=task_id,
                                        payload=payload.model_dump()))

    def _envelope(self, message_type: MessageType, *, task_id: str | None = None,
                  payload: dict[str, Any] | None = None) -> WsEnvelope:
        """构造上行信封，统一填充运行时类型 / 节点 / 租户 / 时间戳。"""
        return WsEnvelope(
            type=message_type,
            msgId=_new_msg_id(),
            taskId=task_id,
            runtimeType=self._runtime_type,
            nodeId=self._config.node_id,
            tenantId=self._config.tenant_id,
            timestamp=_now_ms(),
            payload=payload,
        )

    def _handler(self) -> RuntimeTaskHandler | None:
        return self._handlers.get(self._runtime_type)

    @property
    def _runtime_type(self) -> RuntimeType:
        try:
            return RuntimeType(self._config.runtime_type)
        except ValueError:
            # 未知 runtime_type 不致命：回退 UNKNOWN（控制面亦容忍未知，不影响其余消息）
            logger.warning("unknown runtime_type=%s; fallback to UNKNOWN", self._config.runtime_type)
            return RuntimeType.UNKNOWN

    @property
    def _tag(self) -> str:
        """日志短标签：model-puller → PULLER，model-trainer → TRAINER。"""
        return self._config.runtime_type.replace("model-", "").replace("-", "_").upper()

    async def _send(self, envelope: WsEnvelope) -> None:
        async with self._send_lock:
            ws = self._ws
            if ws is None:
                raise RuntimeError("not connected")
            try:
                await ws.send(envelope.model_dump_json(exclude_none=True))
            except Exception as exc:  # noqa: BLE001 - 发送失败视为连接损坏
                logger.debug("ws send failed: %s", exc)
                raise

    def stop(self) -> None:
        self._running = False


def _new_msg_id() -> str:
    import uuid
    return str(uuid.uuid4())


def _now_ms() -> int:
    import time
    return int(time.time() * 1000)


def _decode(raw: str | bytes) -> dict[str, Any]:
    import json
    if isinstance(raw, bytes):
        raw = raw.decode("utf-8")
    return json.loads(raw)
