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
import com.maas.dataset.domain.port.DatasetImportCommandPort;
import com.maas.dataset.domain.vo.DatasetImportAssignment;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.stereotype.Component;

/**
 * 基于 WebSocket 的导入指令发送器（{@link DatasetImportCommandPort} 实现）。
 *
 * <p>分层：adapter/ws。把领域规格转换为 {@code TASK_ASSIGN.spec}（复用 pullSpec 结构）。</p>
 */
@Component
public class WebSocketImportCommandSender implements DatasetImportCommandPort {

    private static final Logger log = LoggerFactory.getLogger(WebSocketImportCommandSender.class);

    private final RuntimeSessionRegistry registry;
    private final WsEnvelopeCodec codec;
    private final com.fasterxml.jackson.databind.ObjectMapper objectMapper;

    public WebSocketImportCommandSender(RuntimeSessionRegistry registry, WsEnvelopeCodec codec,
                                        com.fasterxml.jackson.databind.ObjectMapper objectMapper) {
        this.registry = registry;
        this.codec = codec;
        this.objectMapper = objectMapper;
    }

    @Override
    public boolean isImporterOnline(long tenantId) {
        return registry.findImporter(tenantId).isPresent();
    }

    @Override
    public void assignImportTask(DatasetImportAssignment assignment) {
        long tenantId = TenantContext.getTenantId();
        RuntimeSession session = registry.findImporter(tenantId)
                .orElseThrow(() -> new IllegalStateException("no online dataset-importer"));
        ObjectNode payload = objectMapper.createObjectNode();
        payload.put("component", WsRuntimeType.DATASET_IMPORTER.wireName());
        payload.put("timeoutSeconds", assignment.timeoutSeconds());
        payload.set("spec", buildSpec(assignment));
        session.send(encode(codec.build(WsMessageType.TASK_ASSIGN, WsRuntimeType.DATASET_IMPORTER,
                session.getNodeId(), tenantId, assignment.taskId(), TraceIdHolder.get(), payload)));
        log.info("[HUB TASK ASSIGN] taskId={} nodeId={} spec={}",
                assignment.taskId(), session.getNodeId(), payload.path("spec"));
    }

    @Override
    public void cancelTask(String taskId, String reason) {
        long tenantId = TenantContext.getTenantId();
        registry.findImporter(tenantId).ifPresent(session -> {
            ObjectNode payload = objectMapper.createObjectNode();
            payload.put("reason", reason);
            session.send(encode(codec.build(WsMessageType.TASK_CANCEL, WsRuntimeType.DATASET_IMPORTER,
                    session.getNodeId(), tenantId, taskId, TraceIdHolder.get(), payload)));
            log.info("[HUB TASK CANCEL] taskId={} nodeId={} reason={}", taskId, session.getNodeId(), reason);
        });
    }

    /** 构造 spec（复用 pullSpec：source/repoId/revision/files/targetUri/secretRef）。 */
    private ObjectNode buildSpec(DatasetImportAssignment assignment) {
        ObjectNode spec = objectMapper.createObjectNode();
        spec.put("source", assignment.source());
        spec.put("repoId", assignment.repoId());
        if (assignment.revision() == null) {
            spec.putNull("revision");
        } else {
            spec.put("revision", assignment.revision());
        }
        if (assignment.files() == null) {
            spec.putNull("files");
        } else {
            spec.set("files", objectMapper.valueToTree(assignment.files()));
        }
        spec.put("targetUri", assignment.targetUri());
        if (assignment.secretRef() == null) {
            spec.putNull("secretRef");
        } else {
            spec.put("secretRef", assignment.secretRef());
        }
        return spec;
    }

    private String encode(com.maas.common.runtime.ws.WsEnvelope envelope) {
        try {
            return codec.encode(envelope);
        } catch (Exception ex) {
            throw new IllegalStateException("failed to encode ws envelope", ex);
        }
    }
}
