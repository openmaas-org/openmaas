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
import com.maas.dataset.domain.port.DatasetTransformCommandPort;
import com.maas.dataset.domain.vo.DatasetTransformAssignment;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.stereotype.Component;

/** 基于 WebSocket 的数据集派生指令发送器。 */
@Component
public class WebSocketDatasetTransformCommandSender implements DatasetTransformCommandPort {

    private static final Logger log = LoggerFactory.getLogger(WebSocketDatasetTransformCommandSender.class);

    private final RuntimeSessionRegistry registry;
    private final WsEnvelopeCodec codec;
    private final com.fasterxml.jackson.databind.ObjectMapper objectMapper;

    public WebSocketDatasetTransformCommandSender(RuntimeSessionRegistry registry, WsEnvelopeCodec codec,
                                                  com.fasterxml.jackson.databind.ObjectMapper objectMapper) {
        this.registry = registry;
        this.codec = codec;
        this.objectMapper = objectMapper;
    }

    @Override
    public boolean isTransformerOnline(long tenantId) {
        return registry.findTransformer(tenantId).isPresent();
    }

    @Override
    public void assignTransformTask(DatasetTransformAssignment assignment) {
        long tenantId = TenantContext.getTenantId();
        RuntimeSession session = registry.findTransformer(tenantId)
                .orElseThrow(() -> new IllegalStateException("no online dataset-transformer"));
        ObjectNode spec = objectMapper.createObjectNode();
        spec.put("datasetId", assignment.datasetId());
        spec.put("version", assignment.sourceVersion());
        spec.put("storagePrefix", assignment.storagePrefix());
        spec.put("outputPrefix", assignment.outputPrefix());
        try {
            spec.set("operations", objectMapper.readTree(assignment.opsJson()));
        } catch (Exception ex) {  // noqa: BLE001
            spec.putArray("operations");
        }
        spec.putNull("options");
        ObjectNode payload = objectMapper.createObjectNode();
        payload.put("component", WsRuntimeType.DATASET_TRANSFORMER.wireName());
        payload.put("timeoutSeconds", assignment.timeoutSeconds());
        payload.set("spec", spec);
        session.send(encode(codec.build(WsMessageType.TASK_ASSIGN, WsRuntimeType.DATASET_TRANSFORMER,
                session.getNodeId(), tenantId, assignment.taskId(), TraceIdHolder.get(), payload)));
        log.info("[HUB TRANSFORM ASSIGN] taskId={} nodeId={} spec={}",
                assignment.taskId(), session.getNodeId(), spec);
    }

    @Override
    public void cancelTask(String taskId, String reason) {
        long tenantId = TenantContext.getTenantId();
        registry.all().stream()
                .filter(s -> s.getRuntimeType() == WsRuntimeType.DATASET_TRANSFORMER
                        && s.getTenantId() == tenantId && s.isAuthenticated())
                .forEach(session -> {
                    ObjectNode payload = objectMapper.createObjectNode();
                    payload.put("reason", reason);
                    session.send(encode(codec.build(WsMessageType.TASK_CANCEL, WsRuntimeType.DATASET_TRANSFORMER,
                            session.getNodeId(), tenantId, taskId, TraceIdHolder.get(), payload)));
                });
    }

    private String encode(com.maas.common.runtime.ws.WsEnvelope envelope) {
        try {
            return codec.encode(envelope);
        } catch (Exception ex) {
            throw new IllegalStateException("failed to encode ws envelope", ex);
        }
    }
}
