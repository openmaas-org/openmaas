/*
 * AI-MaaS - AI Model as a Service Platform
 * Copyright (c) 2026 清如许 <solomonxu@163.com>
 * SPDX-License-Identifier: Apache-2.0
 */

package com.maas.compress.adapter.ws;

import com.fasterxml.jackson.core.JsonProcessingException;
import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.maas.common.core.tenant.TenantContext;
import com.maas.common.core.trace.TraceIdHolder;
import com.maas.common.runtime.ws.WsEnvelope;
import com.maas.common.runtime.ws.WsPayloads;
import com.maas.compress.app.handler.TaskAckHandler;
import com.maas.compress.app.handler.TaskErrorHandler;
import com.maas.compress.app.handler.TaskLogHandler;
import com.maas.compress.app.handler.TaskProgressHandler;
import com.maas.compress.app.handler.TaskResultHandler;
import com.maas.compress.app.service.CompressJobDispatchService;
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
    private final CompressJobDispatchService dispatchService;
    private final TaskAckHandler taskAckHandler;
    private final TaskProgressHandler taskProgressHandler;
    private final TaskResultHandler taskResultHandler;
    private final TaskErrorHandler taskErrorHandler;
    private final TaskLogHandler taskLogHandler;
    private final ObjectMapper objectMapper;

    public RuntimeMessageRouter(RuntimeSessionRegistry registry,
                                CompressJobDispatchService dispatchService,
                                TaskAckHandler taskAckHandler,
                                TaskProgressHandler taskProgressHandler,
                                TaskResultHandler taskResultHandler,
                                TaskErrorHandler taskErrorHandler,
                                TaskLogHandler taskLogHandler,
                                ObjectMapper objectMapper) {
        this.registry = registry;
        this.dispatchService = dispatchService;
        this.taskAckHandler = taskAckHandler;
        this.taskProgressHandler = taskProgressHandler;
        this.taskResultHandler = taskResultHandler;
        this.taskErrorHandler = taskErrorHandler;
        this.taskLogHandler = taskLogHandler;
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
                default -> log.debug("ignored ws message: {}", envelope.type());
            }
        } catch (Exception ex) {
            log.error("failed to handle ws {} for task {}", envelope.type(), envelope.taskId(), ex);
        } finally {
            TenantContext.clear();
            TraceIdHolder.clear();
        }
    }

    /** 节点注册：解析能力并按方法触发 pending 重派。 */
    private void onNodeRegister(RuntimeSession session, WsEnvelope envelope) {
        List<String> backends = new ArrayList<>();
        if (envelope.payload() != null) {
            for (JsonNode item : envelope.payload()
                    .path("runtimeCapabilities").path("backends")) {
                backends.add(item.asText());
            }
        }
        if (backends.isEmpty() && envelope.nodeId() != null
                && envelope.nodeId().toLowerCase().contains("gguf")) {
            backends.add("gguf");
        }
        session.setBackends(backends);
        registry.register(session);
        log.info("[HUB NODE REGISTER] nodeId={} type={} tenantId={} backends={}",
                envelope.nodeId(), envelope.runtimeType(), envelope.tenantId(), backends);
        dispatchService.redispatchPending(envelope.tenantId(), backends);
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
