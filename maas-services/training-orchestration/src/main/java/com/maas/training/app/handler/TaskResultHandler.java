/*
 * AI-MaaS - AI Model as a Service Platform
 * Copyright (c) 2026 清如许 <solomonxu@163.com>
 * SPDX-License-Identifier: Apache-2.0
 */

package com.maas.training.app.handler;

import com.maas.common.runtime.ws.WsPayloads;
import com.maas.training.domain.entity.TrainingJob;
import com.maas.training.domain.port.ArtifactRegistrar;
import com.maas.training.domain.repository.TrainingJobRepository;
import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.maas.training.domain.vo.ArtifactRegistration;
import com.maas.training.domain.vo.JobStatus;
import com.maas.training.domain.vo.TrainingMethod;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.stereotype.Component;

/**
 * 处理 TASK_RESULT：成功则注册制品、任务 succeeded；取消则 cancelled。
 *
 * <p>分层：app。约定 status 仅 succeeded/cancelled；失败走 TASK_ERROR。
 * 成功时调用 artifact-service 注册产物并回写 {@code output_artifact_id}（替代占位）。</p>
 */
@Component
public class TaskResultHandler {

    private static final Logger log = LoggerFactory.getLogger(TaskResultHandler.class);

    private final TrainingJobRepository jobRepository;
    private final ArtifactRegistrar artifactRegistrar;
    private final com.maas.training.app.support.TrainingJobEventPublisher eventPublisher;
    private final ObjectMapper objectMapper;

    public TaskResultHandler(TrainingJobRepository jobRepository,
                             ArtifactRegistrar artifactRegistrar,
                             com.maas.training.app.support.TrainingJobEventPublisher eventPublisher,
                             ObjectMapper objectMapper) {
        this.jobRepository = jobRepository;
        this.artifactRegistrar = artifactRegistrar;
        this.eventPublisher = eventPublisher;
        this.objectMapper = objectMapper;
    }

    /**
     * 处理任务终态结果。
     *
     * @param taskId  任务 ID
     * @param payload 结果负载
     */
    public void handle(String taskId, WsPayloads.TaskResult payload) {
        TrainingJob job = WsTaskSupport.load(jobRepository, taskId);
        if (job == null || job.isTerminal()) {
            log.warn("ignore TASK_RESULT for job {}", taskId);
            return;
        }
        if ("cancelled".equals(payload.status())) {
            // 暂停触发的运行时停止：保留 paused 状态
            if (job.getStatus() == JobStatus.PAUSED) {
                log.info("training job {} paused, ignore runtime cancelled result", taskId);
                return;
            }
            JsonNode metrics = payload.metrics();
            if (metrics != null
                    && "qos_checkpoint".equals(metrics.path("pauseReason").asText(""))) {
                String checkpoint = metrics.path("checkpointPath").asText("");
                job.setPauseMode("checkpoint");
                job.setCheckpointPath(checkpoint.isBlank() ? "latest" : checkpoint);
                job.markPaused();
                jobRepository.update(job);
                eventPublisher.publish(job);
                log.info("training job {} paused by qos checkpoint preempt", taskId);
                return;
            }
            job.cancel();
            jobRepository.update(job);
            eventPublisher.publish(job);
            return;
        }
        if (!"succeeded".equals(payload.status())) {
            job.markFailed("trainer returned status=" + payload.status());
            jobRepository.update(job);
            eventPublisher.publish(job);
            return;
        }
        if (job.getStatus() == JobStatus.PENDING || job.getStatus() == JobStatus.QUEUED) {
            job.markRunning();
        }
        // 记录运行时上报的模式/精度与指标快照
        com.fasterxml.jackson.databind.JsonNode metrics = payload.metrics();
        String mode = metrics == null ? null : metrics.path("mode").asText(null);
        String precision = metrics == null ? null : metrics.path("precision").asText(null);
        job.applyRuntimeInfo(mode, precision, metrics == null ? null : metrics.toString());
        if (metrics != null) {
            String ckpt = metrics.path("checkpointPath").asText(null);
            if (ckpt == null) {
                ckpt = metrics.path("checkpoint_path").asText(null);
            }
            if (ckpt != null && !ckpt.isBlank()) {
                job.setCheckpointPath(ckpt);   // P3：回写检查点供续跑
            }
        }
        Long artifactId = registerArtifact(job, payload);
        job.markSucceeded(artifactId);
        jobRepository.update(job);
        eventPublisher.publish(job);
        log.info("training job {} succeeded, artifactId={} mode={} precision={}",
                taskId, artifactId, mode, precision);
    }

    /** 注册产物到 artifact-service；失败不阻断任务成功（artifactId 置空）。 */
    private Long registerArtifact(TrainingJob job, WsPayloads.TaskResult payload) {
        try {
            String artifactType = resolveArtifactType(job.getMethod());
            com.fasterxml.jackson.databind.JsonNode metrics = payload.metrics();
            boolean dryRun = metrics != null && metrics.path("dryRun").asBoolean(false);
            String format = dryRun ? "json" : "safetensors";
            String mode = metrics == null ? null : metrics.path("mode").asText(null);
            String precision = metrics == null ? null : metrics.path("precision").asText(null);
            // files 为 metrics.files 数组（可空）；无则按产物类型给出标准清单（name/size）
            String filesJson = normalizedFilesJson(metrics, artifactType);
            // 制品名：优先输出名（已在创建时去重），回退任务名
            String name = job.getOutputName() == null || job.getOutputName().isBlank()
                    ? job.getName() : job.getOutputName();
            ArtifactRegistration registration = new ArtifactRegistration(
                    name, artifactType, "training", job.getId(),
                    job.getBaseModelId(), payload.outputUri(), format, payload.sizeBytes(),
                    payload.checksum(), job.getConfigJson(), mode, precision, filesJson,
                    job.getDescription() == null ? ("training job " + job.getId()) : job.getDescription());
            return artifactRegistrar.register(registration);
        } catch (Exception ex) {
            log.warn("artifact registration failed for job {}: {}", job.getId(), ex.getMessage());
            return null;
        }
    }

    /** 标准化产物文件清单 JSON（metrics.files 优先，缺省按类型给标准清单）。 */
    private String normalizedFilesJson(com.fasterxml.jackson.databind.JsonNode metrics, String artifactType) {
        try {
            var arr = objectMapper.createArrayNode();
            if (metrics != null && metrics.has("files") && metrics.get("files").isArray()) {
                for (com.fasterxml.jackson.databind.JsonNode f : metrics.get("files")) {
                    if (f.isTextual()) {
                        arr.add(objectMapper.createObjectNode().put("name", f.asText()));
                    } else {
                        var o = objectMapper.createObjectNode();
                        o.put("name", f.path("name").asText(f.path("rfilename").asText(null)));
                        if (f.hasNonNull("size")) {
                            o.put("size", f.path("size").asLong());
                        }
                        arr.add(o);
                    }
                }
                return arr.toString();
            }
            java.util.List<String> defaults = switch (artifactType) {
                case "merged" -> java.util.List.of("model.safetensors", "config.json",
                        "tokenizer.json", "tokenizer_config.json", "generation_config.json");
                case "quantized" -> java.util.List.of("model.safetensors", "config.json");
                default -> java.util.List.of("adapter_model.safetensors", "adapter_config.json");
            };
            for (String n : defaults) {
                arr.add(objectMapper.createObjectNode().put("name", n));
            }
            return arr.toString();
        } catch (Exception ex) {  // noqa: BLE001
            return null;
        }
    }

    /** 产物类型映射：lora/qlora/dpo→adapter；full/pretrain→merged；其它→adapter。 */
    private static String resolveArtifactType(TrainingMethod method) {
        if (method == null) {
            return "adapter";
        }
        return switch (method) {
            case LORA, QLORA, DPO -> "adapter";
            case FULL, PRETRAIN -> "merged";
            default -> "adapter";
        };
    }
}
