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
import com.maas.pipeline.domain.vo.PipelineStageKey;
import org.springframework.stereotype.Component;

import java.util.LinkedHashMap;
import java.util.Map;

/**
 * 评测阶段：对已部署制品创建并等待评测任务。
 *
 * <p>分层：app/executor。</p>
 */
@Component
public class EvaluationStageHandler implements PipelineStageHandler {

    private final PipelineCommandClient commandClient;
    private final ObjectMapper objectMapper;
    private final String gatePolicy;

    public EvaluationStageHandler(PipelineCommandClient commandClient, ObjectMapper objectMapper,
                                  @org.springframework.beans.factory.annotation.Value("${maas.pipeline.eval.gate-policy:warn}") String gatePolicy) {
        this.commandClient = commandClient;
        this.objectMapper = objectMapper;
        this.gatePolicy = gatePolicy == null ? "warn" : gatePolicy.trim().toLowerCase();
    }

    @Override
    public PipelineStageKey stageKey() {
        return PipelineStageKey.EVALUATION;
    }

    @Override
    public StageResult execute(PipelineRun run, PipelineStage stage) {
        if (run.getArtifactId() == null || run.getEndpointId() == null) {
            throw new IllegalStateException("评测缺少制品或推理端点");
        }
        JsonNode config = config(run);
        long evalSetId = config.path("evalSetId").asLong(0);
        if (evalSetId <= 0) {
            throw new IllegalStateException("评测缺少金标集");
        }
        String name = "pipe-" + run.getRunId() + "-eval";
        JsonNode existing = findByName(name);
        JsonNode task = existing;
        boolean reused = task != null;
        if (task == null) {
            JsonNode evaluation = config.path("evaluation");
            Map<String, Object> body = new LinkedHashMap<>();
            body.put("name", name);
            body.put("artifactId", run.getArtifactId());
            body.put("inferenceInstanceId", run.getEndpointId());
            body.put("evalSetId", evalSetId);
            body.put("evalType", evaluation.path("evalType").asText("auto"));
            body.put("method", evaluation.path("method").asText("exact"));
            body.put("threshold", evaluation.path("threshold").asDouble(0.8));
            task = commandClient.createEvalTask(body);
        }
        Long taskId = task.path("id").asLong(0);
        if (taskId <= 0) {
            throw new IllegalStateException("评测任务创建失败");
        }
        task = waitEval(taskId);
        boolean gatePassed = task.path("gatePassed").asBoolean(true);
        String metrics = metrics(taskId, task, gatePassed);
        if (!gatePassed && "block".equals(gatePolicy)) {
            throw new IllegalStateException("评测门禁未通过: " + task.path("score").asText("-"));
        }
        return new StageResult("eval_task", taskId, reused, metrics);
    }

    private String metrics(Long taskId, JsonNode task, boolean gatePassed) {
        Map<String, Object> value = new LinkedHashMap<>();
        value.put("evalTaskId", taskId);
        value.put("score", task.path("score").isNumber() ? task.path("score").asDouble() : null);
        value.put("gatePassed", gatePassed);
        value.put("status", task.path("status").asText());
        try {
            return objectMapper.writeValueAsString(value);
        } catch (Exception ex) {  // noqa: BLE001
            return null;
        }
    }

    private JsonNode findByName(String name) {
        JsonNode page = commandClient.evalTaskByName(name);
        JsonNode records = page == null ? null : page.path("records");
        if (records == null || !records.isArray()) {
            return null;
        }
        for (JsonNode item : records) {
            if (name.equals(item.path("name").asText())) {
                return item;
            }
        }
        return null;
    }

    private JsonNode waitEval(Long id) {
        while (true) {
            JsonNode task = commandClient.evalTaskDetail(id);
            String status = task == null ? "missing" : task.path("status").asText("");
            if ("succeeded".equals(status)) {
                return task;
            }
            if ("failed".equals(status) || "cancelled".equals(status) || "missing".equals(status)) {
                throw new IllegalStateException("评测失败: " + (task == null ? "task missing"
                        : task.path("errorMessage").asText(status)));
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

    private static void sleep() {
        try {
            Thread.sleep(3000);
        } catch (InterruptedException ex) {
            Thread.currentThread().interrupt();
            throw new IllegalStateException("评测等待被中断", ex);
        }
    }
}
