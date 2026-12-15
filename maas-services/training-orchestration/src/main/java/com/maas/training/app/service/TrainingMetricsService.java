/*
 * AI-MaaS - AI Model as a Service Platform
 * Copyright (c) 2026 清如许 <solomonxu@163.com>
 * SPDX-License-Identifier: Apache-2.0
 */

package com.maas.training.app.service;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.maas.common.core.error.ErrorCode;
import com.maas.common.core.exception.BizException;
import com.maas.common.minio.MinioTemplate;
import com.maas.training.adapter.web.dto.TrainingMetricsResponse;
import com.maas.training.adapter.web.dto.TrainingMetricsResponse.MetricPoint;
import com.maas.training.domain.entity.TrainingJob;
import com.maas.training.domain.repository.TrainingJobRepository;
import com.maas.training.infrastructure.rpc.ArtifactDetailClient;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.stereotype.Service;

import java.io.InputStream;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.List;

/**
 * 训练完整指标读服务：从产物 `training_metrics.jsonl`（MinIO）解析逐 step 指标。
 *
 * <p>分层：app。仅当产物存在且包含 `training_metrics.jsonl` 时可用（dry-run 产物无此文件）。</p>
 */
@Service
public class TrainingMetricsService {

    private static final Logger log = LoggerFactory.getLogger(TrainingMetricsService.class);
    private static final String METRICS_FILE = "training_metrics.jsonl";

    private final TrainingJobRepository jobRepository;
    private final ArtifactDetailClient artifactDetailClient;
    private final MinioTemplate minioTemplate;
    private final ObjectMapper objectMapper;

    public TrainingMetricsService(TrainingJobRepository jobRepository,
                                  ArtifactDetailClient artifactDetailClient,
                                  MinioTemplate minioTemplate,
                                  ObjectMapper objectMapper) {
        this.jobRepository = jobRepository;
        this.artifactDetailClient = artifactDetailClient;
        this.minioTemplate = minioTemplate;
        this.objectMapper = objectMapper;
    }

    /**
     * 查询训练任务的完整指标。
     *
     * @param taskId 任务 ID
     * @return 指标响应（不可用时 available=false + note）
     * @throws BizException 任务不存在
     */
    public TrainingMetricsResponse metrics(Long taskId) {
        TrainingJob job = jobRepository.findById(taskId)
                .orElseThrow(() -> new BizException(ErrorCode.TRAINING_JOB_NOT_FOUND, "训练任务不存在"));
        if (job.getOutputArtifactId() == null) {
            return unavailable(taskId, "任务暂无产物（未完成或产物注册失败）", List.of());
        }
        ArtifactDetailClient.ArtifactRef ref;
        try {
            ref = artifactDetailClient.fetch(job.getOutputArtifactId());
        } catch (Exception ex) {
            log.warn("[METRICS] fetch artifact failed taskId={} artifactId={}: {}",
                    taskId, job.getOutputArtifactId(), ex.getMessage());
            return unavailable(taskId, "读取制品信息失败", List.of());
        }
        if (ref.storageUri() == null || !ref.files().contains(METRICS_FILE)) {
            return unavailable(taskId, "该产物无训练指标文件（dry-run 产物不含完整指标）", ref.files());
        }
        try (InputStream in = minioTemplate.getObject(bucketOf(ref.storageUri()), keyOf(ref.storageUri()))) {
            String content = new String(in.readAllBytes(), StandardCharsets.UTF_8);
            return new TrainingMetricsResponse(taskId, true, null, ref.files(), parseJsonl(content));
        } catch (Exception ex) {
            log.warn("[METRICS] read metrics failed taskId={} uri={}: {}", taskId, ref.storageUri(), ex.getMessage());
            return unavailable(taskId, "读取指标文件失败", ref.files());
        }
    }

    /** 解析 HF Trainer 的 log_history JSONL 为指标点。 */
    static List<MetricPoint> parseJsonl(String content) {
        List<MetricPoint> points = new ArrayList<>();
        int index = 0;
        for (String line : content.split("\n")) {
            line = line.trim();
            if (line.isEmpty()) {
                continue;
            }
            index++;
            try {
                JsonNode node = new ObjectMapper().readTree(line);
                Double loss = num(node, "loss");
                Double lr = num(node, "learning_rate");
                if (lr == null) {
                    lr = num(node, "learningRate");
                }
                if (loss == null && lr == null) {
                    continue;
                }
                Integer step = node.hasNonNull("step") ? node.get("step").asInt() : index;
                Double epoch = num(node, "epoch");
                points.add(new MetricPoint(step, epoch, loss, lr));
            } catch (Exception ignored) {
                // 跳过无法解析的行
            }
        }
        return points;
    }

    private static Double num(JsonNode node, String field) {
        return node.hasNonNull(field) && node.get(field).isNumber() ? node.get(field).asDouble() : null;
    }

    private static String bucketOf(String uri) {
        return MinioTemplate.parseUri(uri)[0];
    }

    private static String keyOf(String uri) {
        String prefix = MinioTemplate.parseUri(uri)[1];
        return prefix.endsWith("/") ? prefix + METRICS_FILE : prefix + "/" + METRICS_FILE;
    }

    private TrainingMetricsResponse unavailable(Long taskId, String note, List<String> files) {
        return new TrainingMetricsResponse(taskId, false, note, files, List.of());
    }
}
