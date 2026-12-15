/*
 * AI-MaaS - AI Model as a Service Platform
 * Copyright (c) 2026 清如许 <solomonxu@163.com>
 * SPDX-License-Identifier: Apache-2.0
 */

package com.maas.training.adapter.ws;

import com.fasterxml.jackson.core.JsonProcessingException;
import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.maas.common.core.tenant.TenantContext;
import com.maas.common.core.trace.TraceIdHolder;
import com.maas.common.runtime.ws.WsEnvelope;
import com.maas.common.runtime.ws.WsPayloads;
import com.maas.training.app.handler.TaskAckHandler;
import com.maas.training.app.handler.TaskErrorHandler;
import com.maas.training.app.handler.TaskLogHandler;
import com.maas.training.app.handler.TaskProgressHandler;
import com.maas.training.app.handler.TaskResultHandler;
import com.maas.training.app.service.TrainingJobDispatchService;
import com.maas.training.infrastructure.rpc.GpuUsageForwarder;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.stereotype.Component;

import java.util.ArrayList;
import java.util.List;

/**
 * 运行时消息路由器。
 *
 * <p>分层：adapter/ws。NODE_REGISTER 留在 adapter（注册 + 重派），业务结果委托 app handler。</p>
 */
@Component
public class RuntimeMessageRouter {

    private static final Logger log = LoggerFactory.getLogger(RuntimeMessageRouter.class);

    private final RuntimeSessionRegistry registry;
    private final TrainingJobDispatchService dispatchService;
    private final TaskAckHandler taskAckHandler;
    private final TaskProgressHandler taskProgressHandler;
    private final TaskResultHandler taskResultHandler;
    private final TaskErrorHandler taskErrorHandler;
    private final TaskLogHandler taskLogHandler;
    private final GpuUsageForwarder gpuUsageForwarder;
    private final ObjectMapper objectMapper;

    public RuntimeMessageRouter(RuntimeSessionRegistry registry,
                                TrainingJobDispatchService dispatchService,
                                TaskAckHandler taskAckHandler,
                                TaskProgressHandler taskProgressHandler,
                                TaskResultHandler taskResultHandler,
                                TaskErrorHandler taskErrorHandler,
                                TaskLogHandler taskLogHandler,
                                GpuUsageForwarder gpuUsageForwarder,
                                ObjectMapper objectMapper) {
        this.registry = registry;
        this.dispatchService = dispatchService;
        this.taskAckHandler = taskAckHandler;
        this.taskProgressHandler = taskProgressHandler;
        this.taskResultHandler = taskResultHandler;
        this.taskErrorHandler = taskErrorHandler;
        this.taskLogHandler = taskLogHandler;
        this.gpuUsageForwarder = gpuUsageForwarder;
        this.objectMapper = objectMapper;
    }

    /**
     * 分发已鉴权会话的消息。
     *
     * @param session  会话
     * @param envelope 信封
     */
    public void route(RuntimeSession session, WsEnvelope envelope) {
        TenantContext.set(envelope.tenantId());
        TraceIdHolder.set(envelope.traceId());
        log.debug("[WS RECV] messageType={} taskId={} nodeId={} payload={}",
                envelope.type(), envelope.taskId(), envelope.nodeId(), envelope.payload());
        try {
            switch (envelope.type()) {
                case NODE_REGISTER -> onNodeRegister(session, envelope);
                case TASK_ACK -> taskAckHandler.handle(
                        envelope.taskId(), parse(envelope, WsPayloads.TaskAck.class));
                case TASK_PROGRESS -> taskProgressHandler.handle(
                        envelope.taskId(), parse(envelope, WsPayloads.TaskProgress.class));
                case TASK_RESULT -> taskResultHandler.handle(
                        envelope.taskId(), parse(envelope, WsPayloads.TaskResult.class));
                case TASK_ERROR -> taskErrorHandler.handle(
                        envelope.taskId(), parse(envelope, WsPayloads.TaskError.class));
                case TASK_LOG -> taskLogHandler.handle(
                        envelope.taskId(), parse(envelope, WsPayloads.TaskLog.class));
                case NODE_STATUS -> onNodeStatus(envelope);
                default -> log.debug("ignored ws message: {}", envelope.type());
            }
        } catch (Exception ex) {
            log.error("failed to handle ws {} for task {}", envelope.type(), envelope.taskId(), ex);
        } finally {
            TenantContext.clear();
            TraceIdHolder.clear();
        }
    }

    private void onNodeRegister(RuntimeSession session, WsEnvelope envelope) {
        registry.register(session);
        log.info("[HUB NODE REGISTER] nodeId={} type={} tenantId={}",
                envelope.nodeId(), envelope.runtimeType(), envelope.tenantId());
        // 对账：运行时重启后未上报的在途任务视为丢失，置 failed（避免任务永久 running）
        dispatchService.reconcileOnRegister(runningTaskIds(envelope), envelope.nodeId());
        dispatchService.redispatchPending(envelope.tenantId());
    }

    /** 从 NODE_REGISTER payload 读取在途任务 ID 列表。 */
    private List<String> runningTaskIds(WsEnvelope envelope) {
        if (envelope.payload() == null) {
            return List.of();
        }
        List<String> ids = new ArrayList<>();
        for (JsonNode node : envelope.payload().path("runningTasks")) {
            if (node.hasNonNull("taskId")) {
                ids.add(node.path("taskId").asText());
            }
        }
        return ids;
    }

    /** NODE_STATUS：转发 tasks 到 scheduler-service（M1 GPU 可见性）。 */
    private void onNodeStatus(WsEnvelope envelope) {
        if (envelope.payload() == null) {
            return;
        }
        try {
            WsPayloads.NodeStatus status =
                    objectMapper.treeToValue(envelope.payload(), WsPayloads.NodeStatus.class);
            gpuUsageForwarder.forward(envelope.nodeId(), envelope.runtimeType().wireName(),
                    status.tasks());
        } catch (Exception ex) {  // noqa: BLE001 - 解析/转发失败不影响 hub
            log.warn("[GPU FORWARD] parse NODE_STATUS failed nodeId={}: {}",
                    envelope.nodeId(), ex.getMessage());
        }
    }

    private <T> T parse(WsEnvelope envelope, Class<T> type) {
        if (envelope.payload() == null) {
            throw new IllegalArgumentException("missing payload for " + envelope.type());
        }
        try {
            return objectMapper.treeToValue(envelope.payload(), type);
        } catch (JsonProcessingException ex) {
            throw new IllegalArgumentException("bad payload for " + envelope.type(), ex);
        }
    }
}
