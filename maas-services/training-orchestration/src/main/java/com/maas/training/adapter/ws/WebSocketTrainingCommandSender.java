/*
 * AI-MaaS - AI Model as a Service Platform
 * Copyright (c) 2026 清如许 <solomonxu@163.com>
 * SPDX-License-Identifier: Apache-2.0
 */

package com.maas.training.adapter.ws;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.fasterxml.jackson.databind.node.ObjectNode;
import com.maas.common.core.tenant.TenantContext;
import com.maas.common.core.trace.TraceIdHolder;
import com.maas.common.runtime.ws.WsEnvelope;
import com.maas.common.runtime.ws.WsMessageType;
import com.maas.common.runtime.ws.WsRuntimeType;
import com.maas.training.domain.port.TrainingCommandPort;
import com.maas.training.domain.vo.TrainingTaskAssignment;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Component;

/**
 * 基于 WebSocket 的训练指令发送器（{@link TrainingCommandPort} 实现）。
 *
 * <p>分层：adapter/ws。把领域规格转换为 {@code TASK_ASSIGN.trainSpec}；无在线节点抛异常。</p>
 */
@Component
public class WebSocketTrainingCommandSender implements TrainingCommandPort {

    private static final Logger log = LoggerFactory.getLogger(WebSocketTrainingCommandSender.class);

    private final RuntimeSessionRegistry registry;
    private final WsEnvelopeCodec codec;
    private final ObjectMapper objectMapper;
    private final int defaultTimeoutSeconds;

    public WebSocketTrainingCommandSender(RuntimeSessionRegistry registry, WsEnvelopeCodec codec,
                                          ObjectMapper objectMapper,
                                          @Value("${maas.training.default-timeout-seconds:86400}")
                                          int defaultTimeoutSeconds) {
        this.registry = registry;
        this.codec = codec;
        this.objectMapper = objectMapper;
        this.defaultTimeoutSeconds = defaultTimeoutSeconds;
    }

    @Override
    public boolean isTrainerOnline(long tenantId) {
        return registry.findTrainer(tenantId).isPresent();
    }

    @Override
    public void assignTrainTask(TrainingTaskAssignment assignment) {
        long tenantId = TenantContext.getTenantId();
        RuntimeSession session = registry.findTrainer(tenantId)
                .orElseThrow(() -> new IllegalStateException("no online model-trainer"));
        ObjectNode payload = objectMapper.createObjectNode();
        payload.put("component", WsRuntimeType.MODEL_TRAINER.wireName());
        payload.put("timeoutSeconds", defaultTimeoutSeconds);
        payload.set("spec", buildSpec(assignment));
        session.send(encode(codec.build(WsMessageType.TASK_ASSIGN, WsRuntimeType.MODEL_TRAINER,
                session.getNodeId(), tenantId, assignment.taskId(), TraceIdHolder.get(), payload)));
        log.info("[HUB TASK ASSIGN] taskId={} nodeId={} spec={}",
                assignment.taskId(), session.getNodeId(), payload.path("spec"));
    }

    @Override
    public void cancelTask(String taskId, String reason) {
        long tenantId = TenantContext.getTenantId();
        registry.findTrainer(tenantId).ifPresent(session -> {
            ObjectNode payload = objectMapper.createObjectNode();
            payload.put("reason", reason);
            session.send(encode(codec.build(WsMessageType.TASK_CANCEL, WsRuntimeType.MODEL_TRAINER,
                    session.getNodeId(), tenantId, taskId, TraceIdHolder.get(), payload)));
            log.info("[HUB TASK CANCEL] taskId={} nodeId={} reason={}",
                    taskId, session.getNodeId(), reason);
        });
    }
    @Override
    public void requestSaveCheckpoint(String taskId, String nodeId) {
        long tenantId = TenantContext.getTenantId();
        trainerSessionOptional(nodeId).ifPresent(session -> {
            ObjectNode params = objectMapper.createObjectNode();
            params.put("command", "save_checkpoint");
            params.put("taskId", taskId);
            ObjectNode payload = objectMapper.createObjectNode();
            payload.set("params", params);
            session.send(encode(codec.build(WsMessageType.CONFIG_UPDATE, WsRuntimeType.MODEL_TRAINER,
                    session.getNodeId(), tenantId, taskId, TraceIdHolder.get(), payload)));
            log.info("[HUB CONFIG UPDATE] taskId={} command=save_checkpoint nodeId={}",
                    taskId, session.getNodeId());
        });
    }

    @Override
    public void pauseTask(String taskId, String nodeId) {
        long tenantId = TenantContext.getTenantId();
        trainerSessionOptional(nodeId).ifPresent(session -> {
            ObjectNode payload = objectMapper.createObjectNode();
            payload.put("reason", "paused");
            session.send(encode(codec.build(WsMessageType.TASK_CANCEL, WsRuntimeType.MODEL_TRAINER,
                    session.getNodeId(), tenantId, taskId, TraceIdHolder.get(), payload)));
            log.info("[HUB TASK PAUSE] taskId={} nodeId={}", taskId, session.getNodeId());
        });
    }

    /** 解析目标训练会话（可空）：优先按 nodeId 定向，回退任意在线训练节点。 */
    private java.util.Optional<RuntimeSession> trainerSessionOptional(String nodeId) {
        long tenantId = TenantContext.getTenantId();
        return registry.findByNodeId(nodeId, WsRuntimeType.MODEL_TRAINER, tenantId)
                .or(() -> registry.findTrainer(tenantId));
    }

    @Override
    public void requestSaveCheckpoint(String taskId) {
        requestSaveCheckpoint(taskId, null);
    }

    @Override
    public void pauseTask(String taskId) {
        pauseTask(taskId, null);
    }

    /** 构造 trainSpec（仅 schema 允许字段）。 */
    private ObjectNode buildSpec(TrainingTaskAssignment assignment) {
        ObjectNode spec = objectMapper.createObjectNode();
        spec.put("baseModelUri", assignment.baseModelUri());
        spec.put("datasetUri", assignment.datasetUri());
        if (assignment.valDatasetUri() != null && !assignment.valDatasetUri().isBlank()) {
            spec.put("validationUri", assignment.valDatasetUri());
        }
        if (assignment.testDatasetUri() != null && !assignment.testDatasetUri().isBlank()) {
            spec.put("testUri", assignment.testDatasetUri());
        }
        spec.put("method", assignment.method());
        spec.put("outputUri", assignment.outputUri());
        // 向导扩展（ADR-0014，可空；旧作业不含/为 null）
        putNullable(spec, "variantKey", assignment.variantKey());
        putNullable(spec, "valDatasetUri", assignment.valDatasetUri());
        putNullable(spec, "testDatasetUri", assignment.testDatasetUri());
        putNullable(spec, "outputName", assignment.outputName());
        putNullable(spec, "outputPath", assignment.outputPath());
        JsonNode hyperNode = null;
        if (assignment.hyperparamsJson() != null) {
            try {
                hyperNode = objectMapper.readTree(assignment.hyperparamsJson());
            } catch (Exception ex) {
                hyperNode = null;
            }
        }
        if (hyperNode == null || !hyperNode.isObject()) {
            spec.putNull("hyperparams");
            hyperNode = null;
        } else {
            spec.set("hyperparams", hyperNode);
        }
        // backend/precision：从 hyperparams 读取；缺省 backend=dry-run（向后兼容）
        spec.put("backend", textOr(hyperNode, "backend", "dry-run"));
        spec.put("precision", textOr(hyperNode, "precision", null));
        // 续跑：hyperparams.resumeFrom → trainSpec.resumeFrom
        String resumeFrom = textOr(hyperNode, "resumeFrom", null);
        if (resumeFrom == null || resumeFrom.isBlank()) {
            spec.putNull("resumeFrom");
        } else {
            spec.put("resumeFrom", resumeFrom);
        }
        if (assignment.gpuCount() == null) {
            spec.putNull("gpuCount");
        } else {
            spec.put("gpuCount", assignment.gpuCount());
        }
        return spec;
    }

    /** 写入可空文本字段（null/空白 → null）。 */
    private void putNullable(ObjectNode spec, String field, String value) {
        if (value == null || value.isBlank()) {
            spec.putNull(field);
        } else {
            spec.put(field, value);
        }
    }

    /** 从 hyperparams 节点取文本字段；缺失或空返回默认值。 */
    private String textOr(JsonNode node, String field, String fallback) {
        if (node != null && node.hasNonNull(field)) {
            String value = node.get(field).asText();
            return value.isBlank() ? fallback : value;
        }
        return fallback;
    }

    private String encode(WsEnvelope envelope) {
        try {
            return codec.encode(envelope);
        } catch (Exception ex) {
            throw new IllegalStateException("failed to encode ws envelope", ex);
        }
    }
}
