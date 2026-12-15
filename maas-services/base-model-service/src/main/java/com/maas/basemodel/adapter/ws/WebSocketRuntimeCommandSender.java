/*
 * AI-MaaS - AI Model as a Service Platform
 * Copyright (c) 2026 清如许 <solomonxu@163.com>
 * SPDX-License-Identifier: Apache-2.0
 */

package com.maas.basemodel.adapter.ws;

import com.fasterxml.jackson.databind.node.ObjectNode;
import com.maas.basemodel.domain.port.RuntimeCommandPort;
import com.maas.basemodel.domain.vo.PullTaskAssignment;
import com.maas.common.core.tenant.TenantContext;
import com.maas.common.core.trace.TraceIdHolder;
import com.maas.common.runtime.ws.WsMessageType;
import com.maas.common.runtime.ws.WsRuntimeType;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.stereotype.Component;

/**
 * 基于 WebSocket 的运行时指令发送器（{@link RuntimeCommandPort} 实现）。
 *
 * <p>分层：adapter/ws。把领域规格转换为 {@code TASK_ASSIGN} / {@code TASK_CANCEL} 下发；
 * 无在线节点时抛异常由上层降级为等待重派。</p>
 */
@Component
public class WebSocketRuntimeCommandSender implements RuntimeCommandPort {

    private static final Logger log = LoggerFactory.getLogger(WebSocketRuntimeCommandSender.class);

    private final RuntimeSessionRegistry registry;
    private final WsEnvelopeCodec codec;
    private final com.fasterxml.jackson.databind.ObjectMapper objectMapper;

    public WebSocketRuntimeCommandSender(RuntimeSessionRegistry registry, WsEnvelopeCodec codec,
                                         com.fasterxml.jackson.databind.ObjectMapper objectMapper) {
        this.registry = registry;
        this.codec = codec;
        this.objectMapper = objectMapper;
    }

    @Override
    public boolean isPullerOnline(long tenantId) {
        return registry.findPuller(tenantId).isPresent();
    }

    @Override
    public boolean isPullerOnline(long tenantId, String nodeId) {
        return registry.findPuller(tenantId, nodeId).isPresent();
    }

    @Override
    public void assignPullTask(PullTaskAssignment assignment) {
        long tenantId = TenantContext.getTenantId();
        RuntimeSession session = registry.findPuller(tenantId, assignment.pullerNodeId())
                .orElseThrow(() -> new IllegalStateException("no online model-puller"));
        ObjectNode payload = objectMapper.createObjectNode();
        payload.put("component", WsRuntimeType.MODEL_PULLER.wireName());
        payload.put("timeoutSeconds", assignment.timeoutSeconds());
        payload.set("spec", buildSpec(assignment));
        session.send(encode(codec.build(WsMessageType.TASK_ASSIGN, WsRuntimeType.MODEL_PULLER,
                session.getNodeId(), tenantId, assignment.taskId(), TraceIdHolder.get(), payload)));
        log.info("[HUB TASK ASSIGN] taskId={} nodeId={} spec={}",
                assignment.taskId(), session.getNodeId(), payload.path("spec"));
    }

    @Override
    public void cancelTask(String taskId, String reason) {
        long tenantId = TenantContext.getTenantId();
        // 广播取消到所有在线拉取器（任务可能落在任意节点）
        registry.all().stream()
                .filter(s -> s.getRuntimeType() == WsRuntimeType.MODEL_PULLER
                        && s.getTenantId() == tenantId && s.isAuthenticated())
                .forEach(session -> {
                    ObjectNode payload = objectMapper.createObjectNode();
                    payload.put("reason", reason);
                    session.send(encode(codec.build(WsMessageType.TASK_CANCEL, WsRuntimeType.MODEL_PULLER,
                            session.getNodeId(), tenantId, taskId, TraceIdHolder.get(), payload)));
                    log.info("[HUB TASK CANCEL] taskId={} nodeId={} reason={}",
                            taskId, session.getNodeId(), reason);
                });
    }

    @Override
    public boolean isScannerOnline(long tenantId) {
        return registry.findScanner(tenantId).isPresent();
    }

    @Override
    public void assignAssetScanTask(com.maas.basemodel.domain.vo.AssetScanAssignment assignment) {
        long tenantId = TenantContext.getTenantId();
        RuntimeSession session = registry.findScanner(tenantId)
                .orElseThrow(() -> new IllegalStateException("no online model-scanner"));
        ObjectNode spec = objectMapper.createObjectNode();
        spec.put("baseModelId", assignment.baseModelId());
        spec.put("revision", assignment.revision() == null ? "main" : assignment.revision());
        spec.put("storagePrefix", assignment.storagePrefix());
        if (assignment.subPath() == null) {
            spec.putNull("subPath");
        } else {
            spec.put("subPath", assignment.subPath());
        }
        ObjectNode payload = objectMapper.createObjectNode();
        payload.put("component", WsRuntimeType.MODEL_SCANNER.wireName());
        payload.put("timeoutSeconds", 86400);
        payload.set("spec", spec);
        session.send(encode(codec.build(WsMessageType.TASK_ASSIGN, WsRuntimeType.MODEL_SCANNER,
                session.getNodeId(), tenantId, assignment.taskId(), TraceIdHolder.get(), payload)));
        log.info("[HUB ASSET SCAN ASSIGN] taskId={} nodeId={} spec={}",
                assignment.taskId(), session.getNodeId(), spec);
    }

    /** 构造 pullSpec（严格 6 键，schema additionalProperties=false）。 */
    private ObjectNode buildSpec(PullTaskAssignment assignment) {
        ObjectNode spec = objectMapper.createObjectNode();
        spec.put("source", assignment.source());
        spec.put("repoId", assignment.repoId());
        spec.put("revision", assignment.revision());
        if (assignment.files() == null) {
            spec.putNull("files");
        } else {
            spec.set("files", objectMapper.valueToTree(assignment.files()));
        }
        spec.put("targetUri", assignment.targetUri());
        if (assignment.excludePatterns() == null) {
            spec.putNull("excludePatterns");
        } else {
            spec.set("excludePatterns", objectMapper.valueToTree(assignment.excludePatterns()));
        }
        if (assignment.mirrorEndpoint() == null) {
            spec.putNull("endpoint");
        } else {
            spec.put("endpoint", assignment.mirrorEndpoint());
        }
        if (assignment.secretRef() == null) {
            spec.putNull("secretRef");
        } else {
            spec.put("secretRef", assignment.secretRef());
        }
        return spec;
    }

    /** 编码并兜底异常。 */
    private String encode(com.maas.common.runtime.ws.WsEnvelope envelope) {
        try {
            return codec.encode(envelope);
        } catch (Exception ex) {
            throw new IllegalStateException("failed to encode ws envelope", ex);
        }
    }
}
