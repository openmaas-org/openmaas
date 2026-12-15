/*
 * AI-MaaS - AI Model as a Service Platform
 * Copyright (c) 2026 清如许 <solomonxu@163.com>
 * SPDX-License-Identifier: Apache-2.0
 */

package com.maas.pipeline.app.executor;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.maas.pipeline.app.port.PipelineCommandClient;
import com.maas.pipeline.app.port.PipelineResourceClient;
import com.maas.pipeline.domain.entity.PipelineRun;
import com.maas.pipeline.domain.entity.PipelineStage;
import com.maas.pipeline.domain.repository.PipelineStageRepository;
import com.maas.pipeline.domain.vo.PipelineStageKey;
import org.springframework.stereotype.Component;

import java.util.LinkedHashMap;
import java.util.Map;

/**
 * 推理阶段：复用运行中端点、启动停止端点、失败重建。
 *
 * <p>分层：app/executor。</p>
 */
@Component
public class InferenceStageHandler implements PipelineStageHandler {

    private final PipelineCommandClient commandClient;
    private final PipelineResourceClient resourceClient;
    private final PipelineStageRepository stageRepository;
    private final ObjectMapper objectMapper;

    public InferenceStageHandler(PipelineCommandClient commandClient,
                                 PipelineResourceClient resourceClient,
                                 PipelineStageRepository stageRepository,
                                 ObjectMapper objectMapper) {
        this.commandClient = commandClient;
        this.resourceClient = resourceClient;
        this.stageRepository = stageRepository;
        this.objectMapper = objectMapper;
    }

    @Override
    public PipelineStageKey stageKey() {
        return PipelineStageKey.INFERENCE;
    }

    @Override
    public StageResult execute(PipelineRun run, PipelineStage stage) {
        String name = endpointName(run, stage.getAttempt());
        JsonNode endpoint = commandClient.inferenceByName(name);
        boolean reused = endpoint != null;
        if (endpoint != null && "failed".equals(endpoint.path("status").asText())) {
            name = endpointName(run, Math.max(2, stage.getAttempt() + 1));
            endpoint = commandClient.inferenceByName(name);
            reused = endpoint != null;
        }
        if (endpoint == null) {
            endpoint = commandClient.createInference(createBody(run, name));
        }
        Long endpointId = endpoint.path("id").asLong(0);
        if (endpointId <= 0) {
            throw new IllegalStateException("推理端点创建失败");
        }
        String status = endpoint.path("status").asText("");
        if ("stopped".equals(status) || "cold".equals(status)) {
            endpoint = commandClient.startInference(endpointId);
            status = endpoint.path("status").asText("");
        }
        if (!"running".equals(status)) {
            endpoint = waitRunning(endpointId);
        }
        String nodeName = endpoint.path("nodeName").asText("");
        if (!nodeName.isBlank()) {
            stage.setNodeId(nodeName.length() > 64 ? nodeName.substring(0, 64) : nodeName);
            stageRepository.update(stage);
        }
        run.setEndpointId(endpointId);
        return new StageResult("inference_endpoint", endpointId, reused, null);
    }

    @Override
    public void cancel(PipelineRun run, PipelineStage stage) {
        JsonNode endpoint = commandClient.inferenceByName(endpointName(run, stage.getAttempt()));
        if (endpoint != null && endpoint.path("id").asLong(0) > 0) {
            commandClient.releaseInference(endpoint.path("id").asLong());
        }
    }

    private Map<String, Object> createBody(PipelineRun run, String name) {
        JsonNode config = config(run);
        JsonNode deploy = config.path("deploy");
        Long baseModelId = run.getBaseModelId();
        if (baseModelId == null && run.getArtifactId() != null) {
            JsonNode artifact = resourceClient.artifact(run.getArtifactId());
            if (artifact != null && artifact.path("baseModelId").isNumber()) {
                baseModelId = artifact.path("baseModelId").asLong();
                run.setBaseModelId(baseModelId);
            }
        }
        Map<String, Object> body = new LinkedHashMap<>();
        body.put("name", name);
        body.put("baseModelId", baseModelId);
        body.put("artifactId", run.getArtifactId());
        body.put("engine", config.path("engine").asText("vllm"));
        body.put("gpuCount", Math.max(1, deploy.path("gpuCount").asInt(1)));
        if (deploy.hasNonNull("configJson")) {
            body.put("configJson", deploy.path("configJson").asText());
        }
        return body;
    }

    private JsonNode waitRunning(Long endpointId) {
        while (true) {
            JsonNode endpoint = commandClient.inferenceDetail(endpointId);
            String status = endpoint == null ? "missing" : endpoint.path("status").asText("");
            if ("running".equals(status)) {
                return endpoint;
            }
            if ("failed".equals(status) || "stopped".equals(status) || "missing".equals(status)) {
                throw new IllegalStateException("推理端点失败: " + (endpoint == null ? "endpoint missing"
                        : endpoint.path("errorMessage").asText(status)));
            }
            sleep();
        }
    }

    private JsonNode config(PipelineRun run) {
        try {
            return run.getConfigJson() == null || run.getConfigJson().isBlank()
                    ? objectMapper.createObjectNode() : objectMapper.readTree(run.getConfigJson());
        } catch (Exception ex) {  // noqa: BLE001
            return objectMapper.createObjectNode();
        }
    }

    private static String endpointName(PipelineRun run, int attempt) {
        String raw = "pipe-" + run.getRunId() + "-serve";
        if (attempt > 1) {
            raw += "-r" + attempt;
        }
        return raw.length() <= 128 ? raw : raw.substring(0, 128);
    }

    private static void sleep() {
        try {
            Thread.sleep(3000);
        } catch (InterruptedException ex) {
            Thread.currentThread().interrupt();
            throw new IllegalStateException("推理等待被中断", ex);
        }
    }
}
