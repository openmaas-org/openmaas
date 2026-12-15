/*
 * AI-MaaS - AI Model as a Service Platform
 * Copyright (c) 2026 清如许 <solomonxu@163.com>
 * SPDX-License-Identifier: Apache-2.0
 */

package com.maas.serving.adapter.ws;

import com.fasterxml.jackson.core.JsonProcessingException;
import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.maas.common.core.tenant.TenantContext;
import com.maas.common.core.trace.TraceIdHolder;
import com.maas.common.runtime.ws.WsEnvelope;
import com.maas.common.runtime.ws.WsMessageType;
import com.maas.common.runtime.ws.WsPayloads;
import com.maas.common.runtime.ws.WsRuntimeType;
import com.maas.serving.app.handler.ImageGenTaskAckHandler;
import com.maas.serving.app.handler.ImageGenTaskErrorHandler;
import com.maas.serving.app.handler.ImageGenTaskProgressHandler;
import com.maas.serving.app.handler.ImageGenTaskResultHandler;
import com.maas.serving.app.handler.ImageGenTaskSnapshotHandler;
import com.maas.serving.app.handler.TaskAckHandler;
import com.maas.serving.app.handler.TaskErrorHandler;
import com.maas.serving.app.handler.TaskLogHandler;
import com.maas.serving.app.handler.TaskResultHandler;
import com.maas.serving.domain.port.ImageGenWorkerCatalog;
import com.maas.serving.app.service.ImageGenTaskService;
import com.maas.serving.app.service.InferenceCommandService;
import com.maas.serving.app.service.InferenceDispatchService;
import com.maas.serving.infrastructure.rpc.GpuUsageForwarder;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.stereotype.Component;

import java.util.ArrayList;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.concurrent.ConcurrentHashMap;

/**
 * 运行时消息路由器。
 *
 * <p>分层：adapter/ws。</p>
 */
@Component
public class RuntimeMessageRouter {

    private static final Logger log = LoggerFactory.getLogger(RuntimeMessageRouter.class);

    private final RuntimeSessionRegistry registry;
    private final InferenceDispatchService dispatchService;
    private final TaskAckHandler taskAckHandler;
    private final TaskResultHandler taskResultHandler;
    private final TaskErrorHandler taskErrorHandler;
    private final TaskLogHandler taskLogHandler;
    private final ImageGenTaskAckHandler imageGenAckHandler;
    private final ImageGenTaskProgressHandler imageGenProgressHandler;
    private final ImageGenTaskSnapshotHandler imageGenSnapshotHandler;
    private final ImageGenTaskResultHandler imageGenResultHandler;
    private final ImageGenTaskErrorHandler imageGenErrorHandler;
    private final ImageGenWorkerCatalog imageGenWorkerCatalog;
    private final GpuUsageForwarder gpuUsageForwarder;
    private final InferenceCommandService commandService;
    private final ImageGenTaskService imageGenTaskService;
    private final ObjectMapper objectMapper;
    /** 各节点上一次上报的在途 taskId 集合（用于识别空闲卸载导致的 cold）。 */
    private final Map<String, Set<String>> lastTasksByNode = new ConcurrentHashMap<>();

    public RuntimeMessageRouter(RuntimeSessionRegistry registry,
                                InferenceDispatchService dispatchService,
                                TaskAckHandler taskAckHandler,
                                TaskResultHandler taskResultHandler,
                                TaskErrorHandler taskErrorHandler,
                                TaskLogHandler taskLogHandler,
                                ImageGenTaskAckHandler imageGenAckHandler,
                                ImageGenTaskProgressHandler imageGenProgressHandler,
                                ImageGenTaskSnapshotHandler imageGenSnapshotHandler,
                                ImageGenTaskResultHandler imageGenResultHandler,
                                ImageGenTaskErrorHandler imageGenErrorHandler,
                                ImageGenWorkerCatalog imageGenWorkerCatalog,
                                GpuUsageForwarder gpuUsageForwarder,
                                InferenceCommandService commandService,
                                ImageGenTaskService imageGenTaskService,
                                ObjectMapper objectMapper) {
        this.registry = registry;
        this.dispatchService = dispatchService;
        this.taskAckHandler = taskAckHandler;
        this.taskResultHandler = taskResultHandler;
        this.taskErrorHandler = taskErrorHandler;
        this.taskLogHandler = taskLogHandler;
        this.imageGenAckHandler = imageGenAckHandler;
        this.imageGenProgressHandler = imageGenProgressHandler;
        this.imageGenSnapshotHandler = imageGenSnapshotHandler;
        this.imageGenResultHandler = imageGenResultHandler;
        this.imageGenErrorHandler = imageGenErrorHandler;
        this.imageGenWorkerCatalog = imageGenWorkerCatalog;
        this.gpuUsageForwarder = gpuUsageForwarder;
        this.commandService = commandService;
        this.imageGenTaskService = imageGenTaskService;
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
                case TASK_ACK -> routeAck(envelope);
                case TASK_PROGRESS -> routeProgress(envelope);
                case TASK_SNAPSHOT -> routeSnapshot(envelope);
                case TASK_RESULT -> routeResult(envelope);
                case TASK_ERROR -> routeError(envelope);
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

    private boolean isImageGen(WsEnvelope envelope) {
        return envelope.runtimeType() == WsRuntimeType.IMAGEGEN_WORKER;
    }

    private void routeAck(WsEnvelope envelope) {
        WsPayloads.TaskAck payload = parse(envelope, WsPayloads.TaskAck.class);
        if (isImageGen(envelope)) {
            imageGenAckHandler.handle(envelope.taskId(), envelope.nodeId(), payload);
        } else {
            taskAckHandler.handle(envelope.taskId(), envelope.nodeId(), payload);
        }
    }

    private void routeProgress(WsEnvelope envelope) {
        WsPayloads.TaskProgress payload = parse(envelope, WsPayloads.TaskProgress.class);
        if (isImageGen(envelope)) {
            imageGenProgressHandler.handle(envelope.taskId(), envelope.nodeId(), payload);
        }
    }

    private void routeSnapshot(WsEnvelope envelope) {
        WsPayloads.TaskSnapshot payload = parse(envelope, WsPayloads.TaskSnapshot.class);
        if (isImageGen(envelope)) {
            imageGenSnapshotHandler.handle(envelope.taskId(), envelope.nodeId(), payload);
        }
    }

    private void routeResult(WsEnvelope envelope) {
        WsPayloads.TaskResult payload = parse(envelope, WsPayloads.TaskResult.class);
        if (isImageGen(envelope)) {
            imageGenResultHandler.handle(envelope.taskId(), envelope.nodeId(), payload);
        } else {
            taskResultHandler.handle(envelope.taskId(), envelope.nodeId(), payload);
        }
    }

    private void routeError(WsEnvelope envelope) {
        WsPayloads.TaskError payload = parse(envelope, WsPayloads.TaskError.class);
        if (isImageGen(envelope)) {
            imageGenErrorHandler.handle(envelope.taskId(), envelope.nodeId(), payload);
        } else {
            taskErrorHandler.handle(envelope.taskId(), envelope.nodeId(), payload);
        }
    }

    /** NODE_STATUS：转发 tasks 到 scheduler-service（M1 GPU 可见性）。 */
    private void onNodeStatus(WsEnvelope envelope) {
        if (envelope.payload() == null) {
            return;
        }
        try {
            WsPayloads.NodeStatus status =
                    objectMapper.treeToValue(envelope.payload(), WsPayloads.NodeStatus.class);
            boolean imageGenTask = false;
            for (WsPayloads.GpuTaskUsage task : status.tasks()) {
                if (task.taskId() != null
                        && WsRuntimeType.IMAGEGEN_WORKER.wireName().equals(task.runtimeType())) {
                    imageGenTask = true;
                    imageGenProgressHandler.heartbeat(task.taskId(), envelope.nodeId());
                }
            }
            if (imageGenTask) {
                imageGenWorkerCatalog.heartbeat(envelope.nodeId());
            } else {
                // 空闲后立即释放槽位，避免短任务完成后仍被 reservation 占住。
                imageGenWorkerCatalog.release(envelope.nodeId());
            }
            detectCold(envelope.nodeId(), status);
            gpuUsageForwarder.forward(envelope.nodeId(), envelope.runtimeType().wireName(),
                    status.tasks());
        } catch (Exception ex) {  // noqa: BLE001 - 解析/转发失败不影响 hub
            log.warn("[GPU FORWARD] parse NODE_STATUS failed nodeId={}: {}",
                    envelope.nodeId(), ex.getMessage());
        }
    }

    /**
     * 识别实例从"有任务"变为"无任务"（空闲卸载）→ 置 stopped（cold 语义，可唤醒）。
     * 仅在上一轮确实上报过该任务时判定，避免启动瞬间误判。
     */
    private void detectCold(String nodeId, WsPayloads.NodeStatus status) {
        if (nodeId == null) {
            return;
        }
        Set<String> current = new HashSet<>();
        for (WsPayloads.GpuTaskUsage task : status.tasks()) {
            WsRuntimeType taskType = WsRuntimeType.ofOrNull(task.runtimeType());
            if (task.taskId() != null && taskType != null && taskType.isInferenceRuntime()) {
                current.add(task.taskId());
            }
        }
        Set<String> previous = lastTasksByNode.put(nodeId, current);
        if (previous == null) {
            return;
        }
        for (String taskId : previous) {
            if (!current.contains(taskId)) {
                try {
                    commandService.markColdIfRunning(Long.valueOf(taskId), nodeId);
                } catch (NumberFormatException ignored) {
                    // 非实例 ID 的任务（如模拟任务）忽略
                }
            }
        }
    }

    private void onNodeRegister(RuntimeSession session, WsEnvelope envelope) {
        registry.register(session);
        String bootId = envelope.payload() == null
                ? null : envelope.payload().path("bootId").asText(null);
        session.setBootId(bootId);
        if (envelope.payload() != null && envelope.payload().has("runtimeCapabilities")) {
            try {
                session.setRuntimeCapabilities(objectMapper.treeToValue(
                        envelope.payload().get("runtimeCapabilities"),
                        WsPayloads.RuntimeCapabilities.class));
            } catch (Exception ex) {  // noqa: BLE001 - 能力字段不合法不影响注册
                log.warn("[HUB NODE REGISTER] bad runtimeCapabilities nodeId={}: {}",
                        envelope.nodeId(), ex.getMessage());
            }
        }
        log.info("[HUB NODE REGISTER] nodeId={} type={} tenantId={} capabilities={}",
                envelope.nodeId(), envelope.runtimeType(), envelope.tenantId(),
                session.getRuntimeCapabilities());
        if (envelope.runtimeType().isInferenceRuntime()) {
            // 对账：运行时重启后未上报的在途实例视为丢失，置 failed（避免实例永久 running）
            dispatchService.reconcileOnRegister(runningTaskIds(envelope), envelope.nodeId());
            dispatchService.redispatchPending(envelope.tenantId());
        } else if (envelope.runtimeType() == WsRuntimeType.IMAGEGEN_WORKER) {
            List<String> running = runningTaskIds(envelope);
            imageGenTaskService.reconcileWorkerOnRegister(envelope.nodeId(), bootId, running);
            if (running.isEmpty()) {
                imageGenWorkerCatalog.release(envelope.nodeId());
            } else {
                imageGenWorkerCatalog.heartbeat(envelope.nodeId());
            }
        }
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
