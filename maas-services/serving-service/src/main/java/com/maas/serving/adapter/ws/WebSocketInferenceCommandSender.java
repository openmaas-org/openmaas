/*
 * AI-MaaS - AI Model as a Service Platform
 * Copyright (c) 2026 清如许 <solomonxu@163.com>
 * SPDX-License-Identifier: Apache-2.0
 */

package com.maas.serving.adapter.ws;

import com.fasterxml.jackson.databind.node.ObjectNode;
import com.maas.common.core.tenant.TenantContext;
import com.maas.common.core.trace.TraceIdHolder;
import com.maas.common.runtime.ws.WsEnvelope;
import com.maas.common.runtime.ws.WsMessageType;
import com.maas.common.runtime.ws.WsRuntimeType;
import com.maas.serving.domain.port.InferenceCommandPort;
import com.maas.serving.domain.vo.ServeAssignment;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Component;

/**
 * 基于 WebSocket 的推理指令发送器（{@link InferenceCommandPort} 实现）。
 *
 * <p>分层：adapter/ws。</p>
 */
@Component
public class WebSocketInferenceCommandSender implements InferenceCommandPort {

    private static final Logger log = LoggerFactory.getLogger(WebSocketInferenceCommandSender.class);

    private final RuntimeSessionRegistry registry;
    private final WsEnvelopeCodec codec;
    private final com.fasterxml.jackson.databind.ObjectMapper objectMapper;
    private final int defaultTimeoutSeconds;
    private final String preferredNode;

    public WebSocketInferenceCommandSender(RuntimeSessionRegistry registry, WsEnvelopeCodec codec,
                                           com.fasterxml.jackson.databind.ObjectMapper objectMapper,
                                           @Value("${maas.serving.deploy-timeout-seconds:600}")
                                           int defaultTimeoutSeconds,
                                           @Value("${maas.serving.worker-node-id:}") String preferredNode) {
        this.registry = registry;
        this.codec = codec;
        this.objectMapper = objectMapper;
        this.defaultTimeoutSeconds = defaultTimeoutSeconds;
        this.preferredNode = preferredNode == null ? "" : preferredNode.trim();
    }

    @Override
    public boolean isServerOnline(long tenantId) {
        return registry.findServer(tenantId, preferredNode).isPresent();
    }

    @Override
    public boolean isServerOnline(long tenantId, String engine) {
        return registry.findServer(tenantId, preferredNode, engine).isPresent();
    }

    @Override
    public String serverNode(long tenantId) {
        return serverNode(tenantId, null);
    }

    @Override
    public String serverNode(long tenantId, String engine) {
        return registry.findServer(tenantId, preferredNode, engine)
                .map(session -> session.getNodeId() == null ? "" : session.getNodeId())
                .orElse("");
    }

    @Override
    public java.util.List<String> serverNodes(long tenantId, String engine) {
        return registry.findServers(tenantId, preferredNode, engine).stream()
                .map(session -> session.getNodeId() == null ? "" : session.getNodeId())
                .filter(node -> !node.isBlank())
                .distinct()
                .toList();
    }

    @Override
    public void assignServe(ServeAssignment assignment) {
        long tenantId = TenantContext.getTenantId();
        RuntimeSession session = (assignment.nodeId() == null || assignment.nodeId().isBlank())
                ? registry.findServer(tenantId, preferredNode, assignment.engine())
                    .orElseThrow(() -> new IllegalStateException(
                            "no compatible inference worker for engine " + assignment.engine()))
                : registry.findNode(assignment.nodeId())
                    .orElseThrow(() -> new IllegalStateException(
                            "target runtime offline: " + assignment.nodeId()));
        WsRuntimeType runtimeType = session.getRuntimeType();
        ObjectNode payload = objectMapper.createObjectNode();
        payload.put("component", runtimeType.wireName());
        payload.put("timeoutSeconds", defaultTimeoutSeconds);
        payload.set("spec", buildSpec(assignment));
        session.send(encode(codec.build(WsMessageType.TASK_ASSIGN, runtimeType,
                session.getNodeId(), tenantId, assignment.taskId(), TraceIdHolder.get(), payload)));
        log.info("[HUB TASK ASSIGN] taskId={} nodeId={} spec={}",
                assignment.taskId(), session.getNodeId(), payload.path("spec"));
    }

    @Override
    public void stopTask(String taskId, String nodeId, String reason) {
        long tenantId = TenantContext.getTenantId();
        java.util.Optional<RuntimeSession> target = (nodeId == null || nodeId.isBlank())
                ? registry.findServer(tenantId, preferredNode)
                : registry.findNode(nodeId);
        target.ifPresent(session -> {
            ObjectNode payload = objectMapper.createObjectNode();
            payload.put("reason", reason);
            session.send(encode(codec.build(WsMessageType.TASK_CANCEL, session.getRuntimeType(),
                    session.getNodeId(), tenantId, taskId, TraceIdHolder.get(), payload)));
            log.info("[HUB TASK CANCEL] taskId={} nodeId={} reason={}",
                    taskId, session.getNodeId(), reason);
        });
    }

    /** 构造 serveSpec（仅 schema 允许字段；兼容旧 Ollama 字段与新 inference-worker 字段）。 */
    private ObjectNode buildSpec(ServeAssignment assignment) {
        ObjectNode spec = objectMapper.createObjectNode();
        // 旧字段（Ollama 兼容字段）
        spec.put("modelUri", assignment.modelUri());
        spec.put("engine", assignment.engine());
        spec.put("port", assignment.port());
        if (assignment.adapterUri() == null) {
            spec.putNull("adapterUri");
        } else {
            spec.put("adapterUri", assignment.adapterUri());
        }
        // 内容寻址缓存标识（Ollama worker 优先使用 checksum）
        putNullable(spec, "modelChecksum", assignment.modelChecksum());
        putNullable(spec, "adapterChecksum", assignment.adapterChecksum());
        // 新字段（inference-worker：vLLM / transformers+PEFT）
        spec.put("endpointId", assignment.endpointId());
        spec.put("baseModelUri", assignment.modelUri());
        if (assignment.adapterUri() == null) {
            spec.putNull("loraUri");
        } else {
            spec.put("loraUri", assignment.adapterUri());
        }
        spec.put("backend", assignment.engine());
        putNullable(spec, "loraName", assignment.loraName());
        putNullable(spec, "precision", assignment.precision());
        putNullable(spec, "device", assignment.device());
        putNullable(spec, "maxLoras", assignment.maxLoras());
        putNullable(spec, "maxLoraRank", assignment.maxLoraRank());
        if (assignment.dryRun() == null) {
            spec.putNull("dryRun");
        } else {
            spec.put("dryRun", assignment.dryRun());
        }
        if (assignment.idleTtlSeconds() == null) {
            spec.putNull("idleTtlSeconds");
        } else {
            spec.put("idleTtlSeconds", assignment.idleTtlSeconds());
        }
        // 每端点显存预算（MiB；null=运行时默认，Ollama 生效）
        if (assignment.gpuMemoryMb() == null) {
            spec.putNull("gpuMemoryMb");
        } else {
            spec.put("gpuMemoryMb", assignment.gpuMemoryMb());
        }
        // 每端点显存利用率（0.05~0.95；null=运行时默认，仅 vLLM 生效）
        if (assignment.gpuMemoryUtil() == null) {
            spec.putNull("gpuMemoryUtil");
        } else {
            spec.put("gpuMemoryUtil", assignment.gpuMemoryUtil());
        }
        // 最大上下文长度（>=128；null=模型默认）
        if (assignment.maxModelLen() == null) {
            spec.putNull("maxModelLen");
        } else {
            spec.put("maxModelLen", assignment.maxModelLen());
        }
        return spec;
    }

    /** 可空字符串/数字字段：有值则写入，否则写 null（schema 允许 null）。 */
    private static void putNullable(ObjectNode spec, String field, Object value) {
        if (value == null) {
            spec.putNull(field);
        } else if (value instanceof Integer i) {
            spec.put(field, i);
        } else {
            spec.put(field, value.toString());
        }
    }

    private String encode(WsEnvelope envelope) {
        try {
            return codec.encode(envelope);
        } catch (Exception ex) {
            throw new IllegalStateException("failed to encode ws envelope", ex);
        }
    }
}
