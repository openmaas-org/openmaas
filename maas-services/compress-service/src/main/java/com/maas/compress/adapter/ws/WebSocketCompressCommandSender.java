/*
 * AI-MaaS - AI Model as a Service Platform
 * Copyright (c) 2026 清如许 <solomonxu@163.com>
 * SPDX-License-Identifier: Apache-2.0
 */

package com.maas.compress.adapter.ws;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.fasterxml.jackson.databind.node.ObjectNode;
import com.maas.common.core.tenant.TenantContext;
import com.maas.common.core.trace.TraceIdHolder;
import com.maas.common.runtime.ws.WsEnvelope;
import com.maas.common.runtime.ws.WsMessageType;
import com.maas.common.runtime.ws.WsRuntimeType;
import com.maas.compress.adapter.ws.config.RuntimeWsProperties;
import com.maas.compress.domain.port.CompressCommandPort;
import com.maas.compress.domain.vo.CompressTaskAssignment;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.stereotype.Component;

/**
 * 基于 WebSocket 的压缩指令发送器（{@link CompressCommandPort} 实现）。
 *
 * <p>分层：adapter/ws。把领域规格转换为 {@code TASK_ASSIGN.spec}（compressSpec）；无在线节点抛异常。</p>
 */
@Component
public class WebSocketCompressCommandSender implements CompressCommandPort {

    private static final Logger log = LoggerFactory.getLogger(WebSocketCompressCommandSender.class);

    private final RuntimeSessionRegistry registry;
    private final WsEnvelopeCodec codec;
    private final ObjectMapper objectMapper;
    private final RuntimeWsProperties properties;

    public WebSocketCompressCommandSender(RuntimeSessionRegistry registry, WsEnvelopeCodec codec,
                                          ObjectMapper objectMapper, RuntimeWsProperties properties) {
        this.registry = registry;
        this.codec = codec;
        this.objectMapper = objectMapper;
        this.properties = properties;
    }

    @Override
    public boolean isCompressorOnline(long tenantId) {
        return registry.findCompressor(tenantId).isPresent();
    }

    @Override
    public boolean isCompressorOnline(long tenantId, String method) {
        return registry.findCompressor(tenantId, method).isPresent();
    }

    @Override
    public void assignCompressTask(CompressTaskAssignment assignment) {
        long tenantId = TenantContext.getTenantId();
        RuntimeSession session = registry.findCompressor(tenantId, assignment.method())
                .orElseThrow(() -> new IllegalStateException(
                        "no online model-compressor for method " + assignment.method()));
        ObjectNode payload = objectMapper.createObjectNode();
        payload.put("component", WsRuntimeType.MODEL_COMPRESSOR.wireName());
        payload.put("timeoutSeconds", properties.getDefaultTimeoutSeconds());
        payload.set("spec", buildSpec(assignment));
        session.send(encode(codec.build(WsMessageType.TASK_ASSIGN, WsRuntimeType.MODEL_COMPRESSOR,
                session.getNodeId(), tenantId, assignment.taskId(), TraceIdHolder.get(), payload)));
        log.info("[HUB TASK ASSIGN] taskId={} nodeId={} spec={}",
                assignment.taskId(), session.getNodeId(), payload.path("spec"));
    }

    @Override
    public void cancelTask(String taskId, String reason) {
        long tenantId = TenantContext.getTenantId();
        for (RuntimeSession session : registry.findCompressors(tenantId)) {
            ObjectNode payload = objectMapper.createObjectNode();
            payload.put("reason", reason);
            session.send(encode(codec.build(WsMessageType.TASK_CANCEL, WsRuntimeType.MODEL_COMPRESSOR,
                    session.getNodeId(), tenantId, taskId, TraceIdHolder.get(), payload)));
            log.info("[HUB TASK CANCEL] taskId={} nodeId={} reason={}",
                    taskId, session.getNodeId(), reason);
        }
    }

    /** 构造 compressSpec（仅 schema 允许字段）。 */
    private ObjectNode buildSpec(CompressTaskAssignment assignment) {
        ObjectNode spec = objectMapper.createObjectNode();
        spec.put("sourceUri", assignment.sourceUri());
        spec.put("method", assignment.method());
        spec.put("targetQuant", assignment.targetQuant());
        if (assignment.calibrationUri() == null) {
            spec.putNull("calibrationUri");
        } else {
            spec.put("calibrationUri", assignment.calibrationUri());
        }
        spec.put("outputUri", assignment.outputUri());
        if (assignment.sourceSizeBytes() == null) {
            spec.putNull("sourceSizeBytes");
        } else {
            spec.put("sourceSizeBytes", assignment.sourceSizeBytes());
        }
        if (assignment.configJson() == null) {
            spec.putNull("config");
        } else {
            try {
                JsonNode node = objectMapper.readTree(assignment.configJson());
                spec.set("config", node);
            } catch (Exception ex) {
                spec.putNull("config");
            }
        }
        return spec;
    }

    private String encode(WsEnvelope envelope) {
        try {
            return codec.encode(envelope);
        } catch (Exception ex) {
            throw new IllegalStateException("failed to encode ws envelope", ex);
        }
    }
}
