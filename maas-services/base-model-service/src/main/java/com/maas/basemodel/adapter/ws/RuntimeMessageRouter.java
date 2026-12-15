/*
 * AI-MaaS - AI Model as a Service Platform
 * Copyright (c) 2026 清如许 <solomonxu@163.com>
 * SPDX-License-Identifier: Apache-2.0
 */

package com.maas.basemodel.adapter.ws;

import com.fasterxml.jackson.core.JsonProcessingException;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.maas.basemodel.app.handler.TaskAckHandler;
import com.maas.basemodel.app.handler.TaskErrorHandler;
import com.maas.basemodel.app.handler.TaskProgressHandler;
import com.maas.basemodel.app.handler.TaskResultHandler;
import com.maas.basemodel.app.service.ModelPullAppService;
import com.maas.basemodel.app.service.ModelAssetScanService;
import com.maas.basemodel.app.handler.ModelAssetScanMessageHandler;
import com.maas.common.runtime.ws.WsRuntimeType;
import com.maas.common.core.tenant.TenantContext;
import com.maas.common.core.trace.TraceIdHolder;
import com.maas.common.runtime.ws.WsEnvelope;
import com.maas.common.runtime.ws.WsPayloads;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.stereotype.Component;

/**
 * 运行时消息路由器。
 *
 * <p>分层：adapter/ws。按消息类型分发：连接层（NODE_REGISTER）留在 adapter，
 * 业务结果（ACK/PROGRESS/RESULT/ERROR）委托 app handler；统一设置租户与链路上下文。</p>
 */
@Component
public class RuntimeMessageRouter {

    private static final Logger log = LoggerFactory.getLogger(RuntimeMessageRouter.class);

    private final RuntimeSessionRegistry registry;
    private final ModelPullAppService pullAppService;
    private final TaskAckHandler taskAckHandler;
    private final TaskProgressHandler taskProgressHandler;
    private final TaskResultHandler taskResultHandler;
    private final TaskErrorHandler taskErrorHandler;
    private final ModelAssetScanMessageHandler assetScanHandler;
    private final ModelAssetScanService assetScanService;
    private final ObjectMapper objectMapper;

    public RuntimeMessageRouter(RuntimeSessionRegistry registry,
                                ModelPullAppService pullAppService,
                                TaskAckHandler taskAckHandler,
                                TaskProgressHandler taskProgressHandler,
                                TaskResultHandler taskResultHandler,
                                TaskErrorHandler taskErrorHandler,
                                ModelAssetScanMessageHandler assetScanHandler,
                                ModelAssetScanService assetScanService,
                                ObjectMapper objectMapper) {
        this.registry = registry;
        this.pullAppService = pullAppService;
        this.taskAckHandler = taskAckHandler;
        this.taskProgressHandler = taskProgressHandler;
        this.taskResultHandler = taskResultHandler;
        this.taskErrorHandler = taskErrorHandler;
        this.assetScanHandler = assetScanHandler;
        this.assetScanService = assetScanService;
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
        boolean scanner = session.getRuntimeType() == WsRuntimeType.MODEL_SCANNER;
        try {
            switch (envelope.type()) {
                case NODE_REGISTER -> onNodeRegister(session, envelope);
                case NODE_STATUS -> onNodeStatus(session, envelope);
                case TASK_ACK -> {
                    if (scanner) {
                        assetScanHandler.onAck(envelope.taskId(), parse(envelope, WsPayloads.TaskAck.class));
                    } else {
                        taskAckHandler.handle(envelope.taskId(), parse(envelope, WsPayloads.TaskAck.class));
                    }
                }
                case TASK_PROGRESS -> {
                    if (scanner) {
                        assetScanHandler.onProgress(envelope.taskId(), parse(envelope, WsPayloads.TaskProgress.class));
                    } else {
                        taskProgressHandler.handle(envelope.taskId(), parse(envelope, WsPayloads.TaskProgress.class));
                    }
                }
                case TASK_RESULT -> {
                    if (scanner) {
                        assetScanHandler.onResult(envelope.taskId(), parse(envelope, WsPayloads.TaskResult.class));
                    } else {
                        taskResultHandler.handle(envelope.taskId(), parse(envelope, WsPayloads.TaskResult.class));
                    }
                }
                case TASK_ERROR -> {
                    if (scanner) {
                        assetScanHandler.onError(envelope.taskId(), parse(envelope, WsPayloads.TaskError.class));
                    } else {
                        taskErrorHandler.handle(envelope.taskId(), parse(envelope, WsPayloads.TaskError.class));
                    }
                }
                default -> log.debug("ignored ws message: {}", envelope.type());
            }
        } catch (Exception ex) {
            log.error("failed to handle ws {} for task {}", envelope.type(), envelope.taskId(), ex);
        } finally {
            TenantContext.clear();
            TraceIdHolder.clear();
        }
    }

    /** 节点注册：写入注册表并重派该租户 pending 任务。 */
    private void onNodeRegister(RuntimeSession session, WsEnvelope envelope) {
        java.util.List<String> runningTaskIds = null;
        if (envelope.payload() != null) {
            try {
                WsPayloads.NodeRegister register =
                        objectMapper.treeToValue(envelope.payload(), WsPayloads.NodeRegister.class);
                if (register.runtimeCapabilities() != null) {
                    session.setSandboxCapable(register.runtimeCapabilities().sandbox());
                    session.setToolVersions(register.runtimeCapabilities().tools());
                }
                if (register.runningTasks() != null) {
                    runningTaskIds = register.runningTasks().stream()
                            .map(WsPayloads.RunningTask::taskId).toList();
                    session.setRunningTaskIds(runningTaskIds);
                }
            } catch (JsonProcessingException ex) {
                log.debug("parse node register capabilities failed: {}", ex.getMessage());
            }
        }
        registry.register(session);
        log.info("[HUB NODE REGISTER] nodeId={} type={} tenantId={}",
                envelope.nodeId(), envelope.runtimeType(), envelope.tenantId());
        pullAppService.redispatchPending(envelope.tenantId());
        if (envelope.runtimeType() == WsRuntimeType.MODEL_PULLER) {
            // 重启对账：快照中不存在的 RUNNING 拉取任务视为丢失（失败后立即重派，staging 续传）
            if (runningTaskIds != null) {
                pullAppService.reconcileLost(runningTaskIds,
                        "puller restarted, in-flight pull task lost (retriable)");
            }
            pullAppService.redispatchPending(envelope.tenantId());
        }
        if (envelope.runtimeType() == WsRuntimeType.MODEL_SCANNER) {
            // 重启对账：快照中不存在的 RUNNING 扫描任务视为丢失（先失败再重派 pending）
            if (runningTaskIds != null) {
                assetScanService.reconcileLost(runningTaskIds,
                        "scanner restarted, in-flight scan task lost (retriable)");
            }
            assetScanService.redispatchPending(envelope.tenantId());
        }
    }

    /** 节点状态：刷新心跳与在途任务列表。 */
    private void onNodeStatus(RuntimeSession session, WsEnvelope envelope) {
        session.touch();
        if (envelope.payload() != null) {
            try {
                WsPayloads.NodeStatus status =
                        objectMapper.treeToValue(envelope.payload(), WsPayloads.NodeStatus.class);
                if (status.tasks() != null) {
                    session.setRunningTaskIds(status.tasks().stream()
                            .map(WsPayloads.GpuTaskUsage::taskId).filter(java.util.Objects::nonNull)
                            .toList());
                }
            } catch (JsonProcessingException ex) {
                log.debug("parse node status failed: {}", ex.getMessage());
            }
        }
    }

    /** 解析 payload 为具体协议模型。 */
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
