/*
 * AI-MaaS - AI Model as a Service Platform
 * Copyright (c) 2026 清如许 <solomonxu@163.com>
 * SPDX-License-Identifier: Apache-2.0
 */

package com.maas.eval.app.service;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.maas.eval.domain.entity.EvalResult;
import com.maas.eval.domain.entity.EvalSet;
import com.maas.eval.domain.entity.EvalTask;
import com.maas.eval.domain.port.ArtifactSummaryWriter;
import com.maas.eval.domain.port.GoldenSetReader;
import com.maas.eval.domain.port.InferenceClient;
import com.maas.eval.domain.port.InferenceEndpointResolver;
import com.maas.eval.domain.repository.EvalResultRepository;
import com.maas.eval.domain.repository.EvalSetRepository;
import com.maas.eval.domain.repository.EvalTaskRepository;
import com.maas.eval.domain.service.EvalScorer;
import com.maas.eval.domain.vo.EvalMethod;
import com.maas.eval.domain.vo.EvalSample;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.scheduling.annotation.Async;
import org.springframework.stereotype.Service;

import java.math.BigDecimal;
import java.math.RoundingMode;
import java.time.OffsetDateTime;
import java.util.List;
import java.util.Map;

/**
 * 评测任务执行器（app 层）。
 *
 * <p>分层：app。异步读取金标集、调用推理 endpoint 生成、打分与门禁，并落评测结果。</p>
 */
@Service
public class EvalTaskExecutor {

    private static final Logger log = LoggerFactory.getLogger(EvalTaskExecutor.class);

    private final EvalTaskRepository taskRepository;
    private final EvalSetRepository evalSetRepository;
    private final EvalResultRepository resultRepository;
    private final GoldenSetReader goldenSetReader;
    private final InferenceClient inferenceClient;
    private final InferenceEndpointResolver endpointResolver;
    private final ArtifactSummaryWriter artifactSummaryWriter;
    private final ObjectMapper objectMapper;

    public EvalTaskExecutor(EvalTaskRepository taskRepository, EvalSetRepository evalSetRepository,
                            EvalResultRepository resultRepository, GoldenSetReader goldenSetReader,
                            InferenceClient inferenceClient, InferenceEndpointResolver endpointResolver,
                            ArtifactSummaryWriter artifactSummaryWriter, ObjectMapper objectMapper) {
        this.taskRepository = taskRepository;
        this.evalSetRepository = evalSetRepository;
        this.resultRepository = resultRepository;
        this.goldenSetReader = goldenSetReader;
        this.inferenceClient = inferenceClient;
        this.endpointResolver = endpointResolver;
        this.artifactSummaryWriter = artifactSummaryWriter;
        this.objectMapper = objectMapper;
    }

    /**
     * 异步执行评测。
     *
     * @param taskId 任务 ID
     */
    @Async
    public void run(Long taskId) {
        EvalTask task = taskRepository.findById(taskId).orElse(null);
        if (task == null) {
            return;
        }
        task.markRunning();
        taskRepository.update(task);
        try {
            EvalSet evalSet = evalSetRepository.findById(task.getEvalSetId())
                    .orElseThrow(() -> new IllegalStateException("金标集不存在"));
            if (evalSet.getStorageUri() == null || evalSet.getStorageUri().isBlank()) {
                throw new IllegalStateException("金标集无 storageUri");
            }
            List<EvalSample> samples = goldenSetReader.read(evalSet.getStorageUri());
            if (samples.isEmpty()) {
                throw new IllegalStateException("金标集为空");
            }
            EvalMethod method = resolveMethod(task);
            double threshold = resolveThreshold(task);
            String endpoint = endpointResolver.resolve(task.getInferenceInstanceId());
            EvalOutcome outcome = evaluate(task, samples, method, endpoint, threshold);
            if (outcome.errors() >= samples.size()) {
                throw new IllegalStateException("全部推理请求失败：" + outcome.lastError());
            }
            BigDecimal score = BigDecimal.valueOf(outcome.hits())
                    .divide(BigDecimal.valueOf(samples.size()), 4, RoundingMode.HALF_UP);
            boolean gate = score.doubleValue() >= threshold;
            String metrics = metricsJson(samples.size(), outcome.hits(), method, threshold,
                    outcome.errors());
            task.markSucceeded(score, gate, metrics);
            taskRepository.update(task);
            saveResult(task, score, gate, metrics, "succeeded", null);
            writeBackSummary(task, score, gate, metrics);
            log.info("[EVAL TASK RESULT] taskId={} status=succeeded score={} gate={} hits={}/{} errors={}",
                    taskId, score, gate, outcome.hits(), samples.size(), outcome.errors());
        } catch (Exception ex) {
            task.markFailed(ex.getMessage());
            taskRepository.update(task);
            saveResult(task, null, false, null, "failed", ex.getMessage());
            log.warn("[EVAL TASK RESULT] taskId={} status=failed errorMessage={}", taskId, ex.getMessage());
        }
    }

    /** 逐样本推理并统计命中/错误数；每 5% 写入一次 partial metrics。 */
    private EvalOutcome evaluate(EvalTask task, List<EvalSample> samples, EvalMethod method,
                                 String endpoint, double threshold) {
        int hits = 0;
        int errors = 0;
        String lastError = "";
        int interval = Math.max(1, samples.size() / 20);
        for (int i = 0; i < samples.size(); i++) {
            EvalSample sample = samples.get(i);
            String actual;
            try {
                actual = inferenceClient.complete(endpoint, sample.input());
            } catch (Exception ex) {
                errors++;
                lastError = ex.getMessage() == null ? ex.getClass().getSimpleName() : ex.getMessage();
                log.warn("[EVAL SAMPLE ERROR] taskId={} index={} error={}",
                        task.getId(), i, lastError);
                actual = "";
            }
            if (EvalScorer.hit(method, sample.expected(), actual)) {
                hits++;
            }
            if ((i + 1) % interval == 0 && i + 1 < samples.size()) {
                BigDecimal partial = BigDecimal.valueOf(hits)
                        .divide(BigDecimal.valueOf(i + 1), 4, RoundingMode.HALF_UP);
                try {
                    task.markProgress(partial, metricsJson(i + 1, hits, method, threshold, errors));
                    taskRepository.update(task);
                } catch (Exception ex) {
                    log.warn("[EVAL TASK PROGRESS] taskId={} update failed: {}", task.getId(), ex.getMessage());
                }
            }
        }
        return new EvalOutcome(hits, errors, lastError);
    }

    private String metricsJson(int total, int hits, EvalMethod method, double threshold, int errors) {
        try {
            return objectMapper.writeValueAsString(Map.of(
                    "total", total, "hits", hits, "errors", errors,
                    "method", method.wire(), "threshold", threshold));
        } catch (Exception ex) {
            return "{}";
        }
    }

    /** 单次评测统计。 */
    private record EvalOutcome(int hits, int errors, String lastError) {
    }

    /** 落评测结果（供 artifact 回写/查询）。 */
    private void saveResult(EvalTask task, BigDecimal score, boolean passed,
                            String metrics, String status, String error) {
        EvalResult result = new EvalResult();
        result.setArtifactId(task.getArtifactId());
        result.setEvalSetId(task.getEvalSetId());
        result.setEvalType(task.getEvalType() == null ? null : task.getEvalType().wire());
        result.setScore(score);
        result.setMetricsJson(metrics);
        result.setPassed(passed);
        result.setStatus(status);
        result.setRanAt(OffsetDateTime.now());
        result.setErrorMessage(error);
        resultRepository.save(result);
    }

    /** 回写制品评测摘要（best-effort，不阻断评测成功）。 */
    private void writeBackSummary(EvalTask task, BigDecimal score, boolean gate, String metrics) {
        if (task.getArtifactId() == null) {
            return;
        }
        try {
            String summary = objectMapper.writeValueAsString(Map.of(
                    "score", score, "gatePassed", gate, "evalSetId", task.getEvalSetId(),
                    "metrics", metrics));
            artifactSummaryWriter.write(task.getArtifactId(), summary);
        } catch (Exception ex) {
            log.warn("[ARTIFACT EVAL SUMMARY] write-back failed artifactId={} error={}",
                    task.getArtifactId(), ex.getMessage());
        }
    }

    private EvalMethod resolveMethod(EvalTask task) {
        JsonNode node = parseConfig(task);
        String method = node.path("method").asText("exact");
        return EvalMethod.fromWire(method);
    }

    private double resolveThreshold(EvalTask task) {
        JsonNode node = parseConfig(task);
        return node.path("threshold").asDouble(0.8);
    }

    private JsonNode parseConfig(EvalTask task) {
        try {
            return objectMapper.readTree(task.getMetricsConfigJson() == null
                    ? "{}" : task.getMetricsConfigJson());
        } catch (Exception ex) {
            return objectMapper.createObjectNode();
        }
    }
}
