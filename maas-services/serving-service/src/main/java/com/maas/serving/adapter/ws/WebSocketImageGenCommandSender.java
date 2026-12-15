/*
 * AI-MaaS - AI Model as a Service Platform
 * Copyright (c) 2026 清如许 <solomonxu@163.com>
 * SPDX-License-Identifier: Apache-2.0
 */

package com.maas.serving.adapter.ws;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.fasterxml.jackson.databind.node.ObjectNode;
import com.maas.common.core.tenant.TenantContext;
import com.maas.common.minio.AppOutputPath;
import com.maas.common.runtime.ws.WsEnvelope;
import com.maas.common.runtime.ws.WsMessageType;
import com.maas.common.runtime.ws.WsRuntimeType;
import com.maas.serving.domain.entity.ImageGenTask;
import com.maas.serving.app.service.ImageGenPolicyService;
import com.maas.serving.app.service.ImageGenConditionService;
import com.maas.serving.domain.entity.ImageGenTaskCondition;
import com.maas.serving.domain.port.ImageGenCommandPort;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Component;

/**
 * 图像生成 WS 指令发送器。
 *
 * <p>分层：adapter/ws。只向已注册且能力匹配的 imagegen-worker 下发。</p>
 */
@Component
public class WebSocketImageGenCommandSender implements ImageGenCommandPort {

    private static final Logger log = LoggerFactory.getLogger(WebSocketImageGenCommandSender.class);

    private final RuntimeSessionRegistry registry;
    private final WsEnvelopeCodec codec;
    private final ObjectMapper objectMapper;
    private final int timeoutSeconds;
    private final String defaultOutputBucket;
    private final boolean watermark;
    private final ImageGenPolicyService policyService;
    /** 条件图服务；测试兼容为 null。 */
    private ImageGenConditionService conditionService;

    public WebSocketImageGenCommandSender(
            RuntimeSessionRegistry registry, WsEnvelopeCodec codec, ObjectMapper objectMapper,
            @Value("${maas.imagegen.task-timeout-seconds:300}") int timeoutSeconds,
            @Value("${maas.imagegen.output-bucket:maas-app}") String defaultOutputBucket,
            @Value("${maas.imagegen.postprocess.watermark:false}") boolean watermark,
            ImageGenPolicyService policyService) {
        this.registry = registry;
        this.codec = codec;
        this.objectMapper = objectMapper;
        this.timeoutSeconds = Math.max(30, timeoutSeconds);
        this.defaultOutputBucket = defaultOutputBucket;
        this.watermark = watermark;
        this.policyService = policyService;
    }

    /** 注入条件图服务（保持旧测试构造兼容）。 */
    @Autowired(required = false)
    public void setConditionService(ImageGenConditionService conditionService) {
        this.conditionService = conditionService;
    }

    @Override
    public void assign(ImageGenTask task) {
        if (task.getBaseModelUri() == null || task.getBaseModelUri().isBlank()) {
            throw new IllegalArgumentException("baseModelUri required for task " + task.getId());
        }
        RuntimeSession session = requireSession(task);
        ObjectNode payload = objectMapper.createObjectNode();
        payload.put("component", WsRuntimeType.IMAGEGEN_WORKER.wireName());
        payload.put("timeoutSeconds", timeoutSeconds);
        payload.put("leaseToken", task.getLeaseToken());
        ObjectNode spec = payload.putObject("spec");
        spec.put("modelId", task.getModelId());
        spec.put("baseModelUri", task.getBaseModelUri());
        spec.put("baseDigest", task.getBaseDigest());
        if (task.getAdapterUri() != null && task.getAdapterDigest() != null) {
            spec.put("adapterUri", task.getAdapterUri());
            spec.put("adapterDigest", task.getAdapterDigest());
        }
        if (conditionService != null) {
            conditionService.find(task.getId()).filter(ImageGenTaskCondition::isReady)
                    .ifPresent(condition -> {
                        spec.put("conditionUri", "s3://" + condition.getBucket() + "/"
                                + condition.getObjectKey());
                        spec.put("conditionDigest", condition.getChecksum());
                        spec.put("conditionRole", condition.getRole());
                    });
        }
        spec.put("prompt", task.getPrompt());
        if (task.getNegativePrompt() != null) {
            spec.put("negativePrompt", task.getNegativePrompt());
        }
        spec.put("width", task.getWidth());
        spec.put("height", task.getHeight());
        spec.put("steps", task.getSteps());
        spec.put("cfg", task.getCfg());
        if (task.getSeed() != null) {
            spec.put("seed", task.getSeed());
        }
        spec.put("scheduler", task.getScheduler());
        spec.put("snapshotEnabled", task.isSnapshotEnabled());
        if (task.getSnapshotIntervalSteps() != null) {
            spec.put("snapshotIntervalSteps", task.getSnapshotIntervalSteps());
        }
        spec.put("snapshotMaxCount", task.getSnapshotMaxCount());
        spec.put("outputBucket", task.getOutputBucket() == null || task.getOutputBucket().isBlank()
                ? defaultOutputBucket : task.getOutputBucket());
        spec.put("outputPrefix", AppOutputPath.outputPrefix(
                AppOutputPath.App.IMAGEGEN, task.getTenantId(),
                task.getCreatedAt().toInstant(), task.getId()));
        ObjectNode postprocess = spec.putObject("postprocess");
        postprocess.put("watermark", watermark);
        postprocess.put("nsfw", policyService.nsfwEnabled());
        session.send(encode(codec.build(WsMessageType.TASK_ASSIGN, WsRuntimeType.IMAGEGEN_WORKER,
                session.getNodeId(), task.getTenantId(), String.valueOf(task.getId()), null, payload)));
        log.info("[IMAGEGEN TASK ASSIGN] taskId={} nodeId={} base={} adapter={} size={}x{}",
                task.getId(), session.getNodeId(), task.getBaseDigest(), task.getAdapterDigest(),
                task.getWidth(), task.getHeight());
    }

    @Override
    public void cancel(ImageGenTask task, String reason) {
        RuntimeSession session = requireSession(task);
        ObjectNode payload = objectMapper.createObjectNode();
        payload.put("reason", reason == null || reason.isBlank() ? "cancelled" : reason);
        session.send(encode(codec.build(WsMessageType.TASK_CANCEL, WsRuntimeType.IMAGEGEN_WORKER,
                session.getNodeId(), task.getTenantId(), String.valueOf(task.getId()), null, payload)));
        log.info("[IMAGEGEN TASK CANCEL] taskId={} nodeId={} reason={}",
                task.getId(), session.getNodeId(), reason);
    }

    @Override
    public boolean unload(String nodeId, String reason) {
        long tenantId = TenantContext.getTenantId();
        RuntimeSession session = registry.findNode(nodeId)
                .filter(s -> s.getRuntimeType() == WsRuntimeType.IMAGEGEN_WORKER)
                .filter(s -> s.getTenantId() == 0 || s.getTenantId() == tenantId)
                .orElse(null);
        if (session == null) {
            return false;
        }
        ObjectNode payload = objectMapper.createObjectNode();
        ObjectNode params = payload.putObject("params");
        params.put("action", "unload_model");
        params.put("reason", reason == null || reason.isBlank() ? "manual" : reason);
        session.send(encode(codec.build(WsMessageType.CONFIG_UPDATE, WsRuntimeType.IMAGEGEN_WORKER,
                session.getNodeId(), session.getTenantId(), null, null, payload)));
        log.info("[IMAGEGEN UNLOAD] nodeId={} reason={}", nodeId, reason);
        return true;
    }

    private RuntimeSession requireSession(ImageGenTask task) {
        if (task.getWorkerId() == null || task.getWorkerId().isBlank()) {
            throw new IllegalStateException("task has no worker: " + task.getId());
        }
        return registry.findNode(task.getWorkerId())
                .filter(session -> session.getRuntimeType() == WsRuntimeType.IMAGEGEN_WORKER)
                .orElseThrow(() -> new IllegalStateException(
                        "no online imagegen-worker: " + task.getWorkerId()));
    }

    private String encode(WsEnvelope envelope) {
        try {
            return codec.encode(envelope);
        } catch (Exception ex) {
            throw new IllegalStateException("failed to encode imagegen ws envelope", ex);
        }
    }
}
