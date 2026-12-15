/*
 * AI-MaaS - AI Model as a Service Platform
 * Copyright (c) 2026 清如许 <solomonxu@163.com>
 * SPDX-License-Identifier: Apache-2.0
 */

package com.maas.dataset.adapter.ws;

import com.fasterxml.jackson.core.JsonProcessingException;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.maas.common.core.tenant.TenantContext;
import com.maas.common.core.trace.TraceIdHolder;
import com.maas.common.runtime.ws.WsEnvelope;
import com.maas.common.runtime.ws.WsPayloads;
import com.maas.common.runtime.ws.WsRuntimeType;
import com.maas.dataset.app.handler.DatasetIndexMessageHandler;
import com.maas.dataset.app.handler.DatasetScanMessageHandler;
import com.maas.dataset.app.handler.DatasetTransformMessageHandler;
import com.maas.dataset.app.service.DatasetIndexService;
import com.maas.dataset.app.service.DatasetTransformService;
import com.maas.dataset.app.handler.TaskAckHandler;
import com.maas.dataset.app.handler.TaskErrorHandler;
import com.maas.dataset.app.handler.TaskProgressHandler;
import com.maas.dataset.app.handler.TaskResultHandler;
import com.maas.dataset.app.service.DatasetImportAppService;
import com.maas.dataset.app.service.DatasetScanService;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.stereotype.Component;

/**
 * 运行时消息路由器（dataset-importer hub）。
 *
 * <p>分层：adapter/ws。NODE_REGISTER 留在 adapter（注册 + 重派），业务结果委托 app handler。</p>
 */
@Component
public class RuntimeMessageRouter {

    private static final Logger log = LoggerFactory.getLogger(RuntimeMessageRouter.class);

    private final RuntimeSessionRegistry registry;
    private final DatasetImportAppService importService;
    private final TaskAckHandler taskAckHandler;
    private final TaskProgressHandler taskProgressHandler;
    private final TaskResultHandler taskResultHandler;
    private final TaskErrorHandler taskErrorHandler;
    private final DatasetScanMessageHandler datasetScanHandler;
    private final DatasetScanService datasetScanService;
    private final DatasetTransformMessageHandler datasetTransformHandler;
    private final DatasetTransformService datasetTransformService;
    private final DatasetIndexMessageHandler datasetIndexHandler;
    private final DatasetIndexService datasetIndexService;
    private final ObjectMapper objectMapper;

    public RuntimeMessageRouter(RuntimeSessionRegistry registry,
                                DatasetImportAppService importService,
                                TaskAckHandler taskAckHandler,
                                TaskProgressHandler taskProgressHandler,
                                TaskResultHandler taskResultHandler,
                                TaskErrorHandler taskErrorHandler,
                                DatasetScanMessageHandler datasetScanHandler,
                                DatasetScanService datasetScanService,
                                DatasetTransformMessageHandler datasetTransformHandler,
                                DatasetTransformService datasetTransformService,
                                DatasetIndexMessageHandler datasetIndexHandler,
                                DatasetIndexService datasetIndexService,
                                ObjectMapper objectMapper) {
        this.datasetIndexHandler = datasetIndexHandler;
        this.datasetIndexService = datasetIndexService;
        this.registry = registry;
        this.importService = importService;
        this.taskAckHandler = taskAckHandler;
        this.taskProgressHandler = taskProgressHandler;
        this.taskResultHandler = taskResultHandler;
        this.taskErrorHandler = taskErrorHandler;
        this.datasetScanHandler = datasetScanHandler;
        this.datasetScanService = datasetScanService;
        this.datasetTransformHandler = datasetTransformHandler;
        this.datasetTransformService = datasetTransformService;
        this.objectMapper = objectMapper;
    }

    /** 分发已鉴权会话的消息。 */
    public void route(RuntimeSession session, WsEnvelope envelope) {
        TenantContext.set(envelope.tenantId());
        TraceIdHolder.set(envelope.traceId());
        log.debug("[WS RECV] messageType={} taskId={} nodeId={} payload={}",
                envelope.type(), envelope.taskId(), envelope.nodeId(), envelope.payload());
        boolean scanner = session.getRuntimeType() == WsRuntimeType.DATASET_SCANNER;
        boolean transformer = session.getRuntimeType() == WsRuntimeType.DATASET_TRANSFORMER;
        boolean indexer = session.getRuntimeType() == WsRuntimeType.DATASET_INDEXER;
        try {
            switch (envelope.type()) {
                case NODE_REGISTER -> onNodeRegister(session, envelope);
                case TASK_ACK -> {
                    if (indexer) {
                        datasetIndexHandler.onAck(envelope.taskId(), parse(envelope, WsPayloads.TaskAck.class));
                    } else if (transformer) {
                        datasetTransformHandler.onAck(envelope.taskId(), parse(envelope, WsPayloads.TaskAck.class));
                    } else if (scanner) {
                        datasetScanHandler.onAck(envelope.taskId(), parse(envelope, WsPayloads.TaskAck.class));
                    } else {
                        taskAckHandler.handle(envelope.taskId(), parse(envelope, WsPayloads.TaskAck.class));
                    }
                }
                case TASK_PROGRESS -> {
                    if (indexer) {
                        datasetIndexHandler.onProgress(envelope.taskId(), parse(envelope, WsPayloads.TaskProgress.class));
                    } else if (transformer) {
                        datasetTransformHandler.onProgress(envelope.taskId(), parse(envelope, WsPayloads.TaskProgress.class));
                    } else if (scanner) {
                        datasetScanHandler.onProgress(envelope.taskId(), parse(envelope, WsPayloads.TaskProgress.class));
                    } else {
                        taskProgressHandler.handle(envelope.taskId(), parse(envelope, WsPayloads.TaskProgress.class));
                    }
                }
                case TASK_RESULT -> {
                    if (indexer) {
                        datasetIndexHandler.onResult(envelope.taskId(), parse(envelope, WsPayloads.TaskResult.class));
                    } else if (transformer) {
                        datasetTransformHandler.onResult(envelope.taskId(), parse(envelope, WsPayloads.TaskResult.class));
                    } else if (scanner) {
                        datasetScanHandler.onResult(envelope.taskId(), parse(envelope, WsPayloads.TaskResult.class));
                    } else {
                        taskResultHandler.handle(envelope.taskId(), parse(envelope, WsPayloads.TaskResult.class));
                    }
                }
                case TASK_ERROR -> {
                    if (indexer) {
                        datasetIndexHandler.onError(envelope.taskId(), parse(envelope, WsPayloads.TaskError.class));
                    } else if (transformer) {
                        datasetTransformHandler.onError(envelope.taskId(), parse(envelope, WsPayloads.TaskError.class));
                    } else if (scanner) {
                        datasetScanHandler.onError(envelope.taskId(), parse(envelope, WsPayloads.TaskError.class));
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

    private void onNodeRegister(RuntimeSession session, WsEnvelope envelope) {
        registry.register(session);
        log.info("[HUB NODE REGISTER] nodeId={} type={} tenantId={}",
                envelope.nodeId(), envelope.runtimeType(), envelope.tenantId());
        importService.redispatchPending(envelope.tenantId());
        if (envelope.runtimeType() == WsRuntimeType.DATASET_SCANNER) {
            datasetScanService.redispatchPending(envelope.tenantId());
        }
        if (envelope.runtimeType() == WsRuntimeType.DATASET_TRANSFORMER) {
            datasetTransformService.redispatchPending(envelope.tenantId());
        }
        if (envelope.runtimeType() == WsRuntimeType.DATASET_INDEXER) {
            datasetIndexService.redispatchPending(envelope.tenantId());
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
