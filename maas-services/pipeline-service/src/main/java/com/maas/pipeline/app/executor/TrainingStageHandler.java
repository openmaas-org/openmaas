/*
 * AI-MaaS - AI Model as a Service Platform
 * Copyright (c) 2026 清如许 <solomonxu@163.com>
 * SPDX-License-Identifier: Apache-2.0
 */

package com.maas.pipeline.app.executor;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.maas.pipeline.app.port.PipelineCommandClient;
import com.maas.pipeline.domain.entity.PipelineRun;
import com.maas.pipeline.domain.entity.PipelineStage;
import com.maas.pipeline.domain.repository.PipelineStageRepository;
import com.maas.pipeline.domain.vo.PipelineStageKey;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.stereotype.Component;

import java.util.LinkedHashMap;
import java.util.Map;

/**
 * 训练阶段：同名幂等、失败重试、轮询终态。
 *
 * <p>分层：app/executor。</p>
 */
@Component
public class TrainingStageHandler implements PipelineStageHandler {

    private static final Logger log = LoggerFactory.getLogger(TrainingStageHandler.class);

    private final PipelineCommandClient commandClient;
    private final PipelineStageRepository stageRepository;
    private final ObjectMapper objectMapper;

    public TrainingStageHandler(PipelineCommandClient commandClient,
                                PipelineStageRepository stageRepository,
                                ObjectMapper objectMapper) {
        this.commandClient = commandClient;
        this.stageRepository = stageRepository;
        this.objectMapper = objectMapper;
    }

    @Override
    public PipelineStageKey stageKey() {
        return PipelineStageKey.TRAINING;
    }

    @Override
    public StageResult execute(PipelineRun run, PipelineStage stage) {
        String name = jobName(run);
        JsonNode job = commandClient.trainingByName(name);
        boolean reused = job != null;
        if (job == null) {
            Map<String, Object> body = createBody(run, name);
            log.info("[PIPELINE TRAINING] create run={} body={}", run.getRunId(), body);
            job = commandClient.createTraining(body);
        } else if ("failed".equals(job.path("status").asText())) {
            job = commandClient.retryTraining(job.path("id").asLong());
            reused = false;
        }
        Long jobId = job.path("id").asLong(0);
        if (jobId <= 0) {
            log.warn("[PIPELINE TRAINING] invalid response run={} job={}", run.getRunId(), job);
            throw new IllegalStateException("训练任务创建失败: " + job);
        }
        bindNode(stage, job);
        job = waitTraining(jobId);
        if (jobId > 0 && run.getRetryCount() > 0) {
            reused = false;
        }
        return new StageResult("training_job", jobId, reused, null);
    }

    @Override
    public void cancel(PipelineRun run, PipelineStage stage) {
        JsonNode job = commandClient.trainingByName(jobName(run));
        if (job != null && job.path("id").asLong(0) > 0) {
            String status = job.path("status").asText("");
            if (!"succeeded".equals(status) && !"failed".equals(status) && !"cancelled".equals(status)) {
                commandClient.cancelTraining(job.path("id").asLong());
            }
        }
    }

    private Map<String, Object> createBody(PipelineRun run, String name) {
        JsonNode config = config(run);
        JsonNode training = config.path("training");
        Map<String, Object> body = new LinkedHashMap<>();
        body.put("name", name);
        body.put("baseModelId", run.getBaseModelId());
        body.put("datasetId", run.getDatasetId());
        body.put("method", training.path("method").asText("lora"));
        if (training.hasNonNull("hyperparams") && training.path("hyperparams").isObject()) {
            body.put("hyperparams", objectMapper.convertValue(training.path("hyperparams"), Map.class));
        }
        if (training.hasNonNull("trainerId")) {
            body.put("trainerId", training.path("trainerId").asText());
        }
        if (training.hasNonNull("gpuCount")) {
            body.put("gpuCount", training.path("gpuCount").asInt());
        }
        if (training.hasNonNull("nodeId")) {
            body.put("nodeId", training.path("nodeId").asText());
        }
        if (training.hasNonNull("imageOverride")) {
            body.put("imageOverride", training.path("imageOverride").asText());
        }
        if (config.hasNonNull("nodeId")) {
            body.put("nodeId", config.path("nodeId").asText());
        }
        return body;
    }

    private void bindNode(PipelineStage stage, JsonNode job) {
        String node = job.path("targetNodeId").asText("");
        if (node.isBlank()) {
            node = job.path("engineJobId").asText("");
        }
        if (node.contains(",")) {
            node = node.substring(0, node.indexOf(','));
        }
        if (!node.isBlank()) {
            stage.setNodeId(node.length() > 64 ? node.substring(0, 64) : node);
            stageRepository.update(stage);
        }
    }

    private JsonNode waitTraining(Long jobId) {
        while (true) {
            JsonNode job = commandClient.trainingDetail(jobId);
            String status = job == null ? "missing" : job.path("status").asText("");
            if ("succeeded".equals(status)) {
                return job;
            }
            if ("failed".equals(status) || "cancelled".equals(status) || "abandoned".equals(status)
                    || "missing".equals(status)) {
                String raw = job == null ? "job missing" : job.path("errorMessage").asText(status);
                throw new IllegalStateException("训练失败: " + friendlyError(raw));
            }
            sleep();
        }
    }

    private static String friendlyError(String raw) {
        String message = raw == null ? "" : raw;
        String lower = message.toLowerCase();
        if (lower.contains("tokenizer class") || lower.contains("does not recognize this architecture")
                || lower.contains("model type `qwen3`")) {
            return message + "；原因：训练镜像的 transformers 不支持当前基座模型。"
                    + "建议改用 Qwen2.5，或升级训练镜像到支持该模型的 Transformers 版本。";
        }
        return message;
    }

    private JsonNode config(PipelineRun run) {
        try {
            return run.getConfigJson() == null || run.getConfigJson().isBlank()
                    ? objectMapper.createObjectNode() : objectMapper.readTree(run.getConfigJson());
        } catch (Exception ex) {  // noqa: BLE001
            return objectMapper.createObjectNode();
        }
    }

    private static String jobName(PipelineRun run) {
        String raw = "pipe-" + run.getRunId() + "-train";
        return raw.length() <= 128 ? raw : raw.substring(0, 128);
    }

    private static void sleep() {
        try {
            Thread.sleep(3000);
        } catch (InterruptedException ex) {
            Thread.currentThread().interrupt();
            throw new IllegalStateException("训练等待被中断", ex);
        }
    }
}
