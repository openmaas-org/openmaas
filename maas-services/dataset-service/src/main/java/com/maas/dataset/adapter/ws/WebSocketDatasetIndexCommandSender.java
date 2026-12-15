/*
 * AI-MaaS - AI Model as a Service Platform
 * Copyright (c) 2026 清如许 <solomonxu@163.com>
 * SPDX-License-Identifier: Apache-2.0
 */

package com.maas.dataset.adapter.ws;

import com.fasterxml.jackson.databind.node.ObjectNode;
import com.maas.common.core.tenant.TenantContext;
import com.maas.common.core.trace.TraceIdHolder;
import com.maas.common.runtime.ws.WsMessageType;
import com.maas.common.runtime.ws.WsRuntimeType;
import com.maas.dataset.domain.port.DatasetIndexCommandPort;
import com.maas.dataset.domain.vo.DatasetIndexAssignment;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.stereotype.Component;

/** 基于 WebSocket 的数据集检索索引指令发送器。 */
@Component
public class WebSocketDatasetIndexCommandSender implements DatasetIndexCommandPort {

    private static final Logger log = LoggerFactory.getLogger(WebSocketDatasetIndexCommandSender.class);

    private final RuntimeSessionRegistry registry;
    private final WsEnvelopeCodec codec;
    private final com.fasterxml.jackson.databind.ObjectMapper objectMapper;

    public WebSocketDatasetIndexCommandSender(RuntimeSessionRegistry registry, WsEnvelopeCodec codec,
                                              com.fasterxml.jackson.databind.ObjectMapper objectMapper) {
        this.registry = registry; this.codec = codec; this.objectMapper = objectMapper;
    }

    @Override public boolean isIndexerOnline(long tenantId) {
        return registry.findIndexer(tenantId).isPresent();
    }

    @Override public void assignIndexTask(DatasetIndexAssignment assignment) {
        long tenantId = TenantContext.getTenantId();
        RuntimeSession session = registry.findIndexer(tenantId)
                .orElseThrow(() -> new IllegalStateException("no online dataset-indexer"));
        ObjectNode spec = objectMapper.createObjectNode();
        spec.put("datasetId", assignment.datasetId());
        spec.put("version", assignment.sourceVersion());
        spec.put("storagePrefix", assignment.storagePrefix());
        spec.put("outputPrefix", assignment.outputPrefix());
        spec.putNull("options");
        ObjectNode payload = objectMapper.createObjectNode();
        payload.put("component", WsRuntimeType.DATASET_INDEXER.wireName());
        payload.put("timeoutSeconds", assignment.timeoutSeconds());
        payload.set("spec", spec);
        session.send(encode(codec.build(WsMessageType.TASK_ASSIGN, WsRuntimeType.DATASET_INDEXER,
                session.getNodeId(), tenantId, assignment.taskId(), TraceIdHolder.get(), payload)));
        log.info("[HUB INDEX ASSIGN] taskId={} nodeId={} spec={}",
                assignment.taskId(), session.getNodeId(), spec);
    }

    @Override public void cancelTask(String taskId, String reason) {
        long tenantId = TenantContext.getTenantId();
        registry.all().stream()
                .filter(s -> s.getRuntimeType() == WsRuntimeType.DATASET_INDEXER
                        && s.getTenantId() == tenantId && s.isAuthenticated())
                .forEach(session -> {
                    ObjectNode payload = objectMapper.createObjectNode();
                    payload.put("reason", reason);
                    session.send(encode(codec.build(WsMessageType.TASK_CANCEL, WsRuntimeType.DATASET_INDEXER,
                            session.getNodeId(), tenantId, taskId, TraceIdHolder.get(), payload)));
                });
    }

    private String encode(com.maas.common.runtime.ws.WsEnvelope envelope) {
        try { return codec.encode(envelope); }
        catch (Exception ex) { throw new IllegalStateException("failed to encode ws envelope", ex); }
    }
}
