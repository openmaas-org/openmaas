/*
 * AI-MaaS - AI Model as a Service Platform
 * Copyright (c) 2026 清如许 <solomonxu@163.com>
 * SPDX-License-Identifier: Apache-2.0
 */

package com.maas.dataset.app.handler;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.maas.common.minio.MinioTemplate;
import com.maas.common.runtime.ws.WsPayloads;
import com.maas.dataset.app.service.DatasetTransformService;
import com.maas.dataset.domain.entity.Dataset;
import com.maas.dataset.domain.entity.DatasetTransformTask;
import com.maas.dataset.domain.repository.DatasetRepository;
import com.maas.dataset.domain.repository.DatasetSubsetRepository;
import com.maas.dataset.domain.repository.DatasetTransformTaskRepository;
import com.maas.dataset.domain.vo.DatasetPurpose;
import com.maas.dataset.domain.vo.DatasetReleaseStatus;
import com.maas.dataset.domain.vo.DatasetStatus;
import com.maas.dataset.domain.vo.DatasetSubsetStatus;
import com.maas.dataset.domain.vo.DatasetTransformEvent;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.stereotype.Component;

import java.io.InputStream;
import java.time.OffsetDateTime;
import java.util.LinkedHashMap;
import java.util.Map;

/** 数据集派生处理消息处理：ACK/PROGRESS/RESULT/ERROR；RESULT 时创建派生版本。 */
@Component
public class DatasetTransformMessageHandler {

    private static final Logger log = LoggerFactory.getLogger(DatasetTransformMessageHandler.class);

    private final DatasetTransformTaskRepository taskRepository;
    private final DatasetRepository datasetRepository;
    private final DatasetSubsetRepository subsetRepository;
    private final DatasetTransformService service;
    private final MinioTemplate minioTemplate;
    private final ObjectMapper objectMapper;
    private final com.maas.dataset.app.support.DatasetTransformEventPublisher eventPublisher;

    public DatasetTransformMessageHandler(DatasetTransformTaskRepository taskRepository,
                                          DatasetRepository datasetRepository,
                                          DatasetSubsetRepository subsetRepository,
                                          DatasetTransformService service,
                                          MinioTemplate minioTemplate,
                                          ObjectMapper objectMapper,
                                          com.maas.dataset.app.support.DatasetTransformEventPublisher eventPublisher) {
        this.taskRepository = taskRepository;
        this.datasetRepository = datasetRepository;
        this.subsetRepository = subsetRepository;
        this.service = service;
        this.minioTemplate = minioTemplate;
        this.objectMapper = objectMapper;
        this.eventPublisher = eventPublisher;
    }

    /** TASK_ACK。 */
    public void onAck(String taskId, WsPayloads.TaskAck payload) {
        DatasetTransformTask task = taskRepository.findById(parseId(taskId)).orElse(null);
        if (task == null) {
            return;
        }
        if (payload.accepted()) {
            service.transition(task, DatasetTransformEvent.ACCEPT,
                    Map.of("started_at", OffsetDateTime.now()), null);
        } else {
            service.transition(task, DatasetTransformEvent.FAIL,
                    Map.of("error_message", "transformer rejected: " + payload.reason(),
                            "finished_at", OffsetDateTime.now()), null);
        }
        eventPublisher.publish(task);
    }

    /** TASK_PROGRESS。 */
    public void onProgress(String taskId, WsPayloads.TaskProgress payload) {
        DatasetTransformTask task = taskRepository.findById(parseId(taskId)).orElse(null);
        if (task == null) {
            return;
        }
        service.transition(task, DatasetTransformEvent.PROGRESS,
                Map.of("progress", payload.progress()), null);
        eventPublisher.publish(task);
    }

    /** TASK_RESULT：创建派生版本并完成。 */
    public void onResult(String taskId, WsPayloads.TaskResult payload) {
        DatasetTransformTask task = taskRepository.findById(parseId(taskId)).orElse(null);
        if (task == null) {
            return;
        }
        if (!"succeeded".equals(payload.status())) {
            service.transition(task, DatasetTransformEvent.FAIL,
                    Map.of("error_message", "transformer status=" + payload.status(),
                            "finished_at", OffsetDateTime.now()), null);
            eventPublisher.publish(task);
            return;
        }
        Long derivedId = createDerived(task);
        if (derivedId != null) {
            markSubsetsMaterialized(task);
        }
        String reportJson = readReport(task, payload.outputUri());
        service.completeWithReport(task, reportJson, derivedId);
        eventPublisher.publish(task);
        log.info("[HUB DATASET TRANSFORM RESULT] taskId={} derivedDatasetId={} out={}",
                taskId, derivedId, payload.outputUri());
    }

    /** TASK_ERROR。 */
    public void onError(String taskId, WsPayloads.TaskError payload) {
        DatasetTransformTask task = taskRepository.findById(parseId(taskId)).orElse(null);
        if (task == null) {
            return;
        }
        service.transition(task, DatasetTransformEvent.FAIL,
                Map.of("error_message", payload.code() + ": " + payload.message(),
                        "finished_at", OffsetDateTime.now()), null);
        eventPublisher.publish(task);
    }

    /** 创建派生数据集版本（原始不可变；新版本指向 outputPrefix）。 */
    private Long createDerived(DatasetTransformTask task) {
        Dataset src = datasetRepository.findById(task.getDatasetId()).orElse(null);
        if (src == null) {
            return null;
        }
        Dataset d = new Dataset();
        boolean split = hasSplitOp(task.getOpsJson());
        d.setAssetId(src.getAssetId());
        d.setName(derivedName(src, task));
        d.setTaskType(src.getTaskType());
        d.setModality(src.getModality());
        d.setFormat(src.getFormat());
        d.setSchemaJson(src.getSchemaJson());
        d.setVersion(versionFromOutput(task.getOutputPrefix(), src.getVersion()));
        d.setIsLatest(true);
        d.setStorageUri(task.getOutputPrefix());
        d.setStatus(DatasetStatus.AVAILABLE);
        d.setOrigin(src.getOrigin());
        d.setSourceRepoId(src.getSourceRepoId());
        d.setDescription(src.getDescription());
        d.setLicenseJson(src.getLicenseJson());
        d.setLeakageGroup(src.getLeakageGroup());
        d.setPurpose(split ? DatasetPurpose.TRAINING : src.getPurpose());
        d.setReleaseStatus(split ? DatasetReleaseStatus.RELEASED : DatasetReleaseStatus.DRAFT);
        if (split) {
            d.setReleasedAt(OffsetDateTime.now());
        }
        d.setProvenanceJson(buildProvenance(src, task));
        datasetRepository.clearLatest(src.getName());
        return datasetRepository.save(d).getId();
    }

    /** 配方子集回写 materialized 状态与 URI（best-effort）。 */
    private void markSubsetsMaterialized(DatasetTransformTask task) {
        try {
            Map<Long, String> uris = subsetMaterializedUris(task.getOpsJson(), task.getOutputPrefix(), objectMapper);
            for (Map.Entry<Long, String> entry : uris.entrySet()) {
                subsetRepository.findById(entry.getKey()).ifPresent(subset -> {
                    subset.setStatus(DatasetSubsetStatus.MATERIALIZED);
                    subset.setMaterializedUri(entry.getValue());
                    subsetRepository.update(subset);
                });
            }
        } catch (Exception ex) {  // noqa: BLE001 - 状态回写失败不影响派生结果
            log.warn("[DATASET TRANSFORM] subset status update failed taskId={}: {}",
                    task.getId(), ex.getMessage());
        }
    }

    /** 从 ops.subsets 解析 {subsetId: materializedUri}。 */
    static Map<Long, String> subsetMaterializedUris(String opsJson, String outputPrefix,
                                                    ObjectMapper mapper) {
        Map<Long, String> out = new LinkedHashMap<>();
        String base = outputPrefix == null ? "" : (outputPrefix.endsWith("/") ? outputPrefix : outputPrefix + "/");
        try {
            JsonNode ops = mapper.readTree(opsJson);
            for (JsonNode op : ops) {
                JsonNode subsets = op.path("subsets");
                if (!subsets.isObject()) {
                    continue;
                }
                var fields = subsets.fields();
                while (fields.hasNext()) {
                    var e = fields.next();
                    out.put(e.getValue().asLong(), base + "data/" + e.getKey() + "/");
                }
            }
        } catch (Exception ignored) {
            // 无配方或格式异常时返回空
        }
        return out;
    }

    /** 从输出前缀解析版本号；失败回退源版本 +1。 */
    static int versionFromOutput(String outputPrefix, Integer sourceVersion) {
        if (outputPrefix != null) {
            java.util.regex.Matcher m = java.util.regex.Pattern
                    .compile("/v(\\d+)(?:/|$)").matcher(outputPrefix);
            if (m.find()) {
                return Integer.parseInt(m.group(1));
            }
        }
        return sourceVersion == null ? 2 : sourceVersion + 1;
    }

    /** 派生数据集命名：采样派生 → {name}-{split}-sample-{yyyyMMdd}；否则沿用原名（版本区分）。 */
    private String derivedName(Dataset src, DatasetTransformTask task) {
        try {
            com.fasterxml.jackson.databind.JsonNode ops = objectMapper.readTree(task.getOpsJson());
            if (ops != null && ops.isArray()) {
                for (com.fasterxml.jackson.databind.JsonNode o : ops) {
                    if ("sample".equals(o.path("type").asText())) {
                        String split = o.path("split").asText("");
                        String date = java.time.LocalDate.now()
                                .format(java.time.format.DateTimeFormatter.ofPattern("yyyyMMdd"));
                        return src.getName() + (split.isBlank() ? "" : "-" + split) + "-sample-" + date;
                    }
                }
            }
        } catch (Exception ex) {  // noqa: BLE001
            // 解析失败则回退原名
        }
        return src.getName();
    }

    /** 是否包含 split 操作。 */
    private boolean hasSplitOp(String opsJson) {
        return isTrainingOps(opsJson, objectMapper);
    }

    /** 是否为训练版本 split 操作。 */
    static boolean isTrainingOps(String opsJson, ObjectMapper mapper) {
        try {
            com.fasterxml.jackson.databind.JsonNode ops = mapper.readTree(opsJson);
            if (ops != null && ops.isArray()) {
                for (com.fasterxml.jackson.databind.JsonNode o : ops) {
                    String type = o.path("type").asText();
                    if ("split".equals(type) || "copy-splits".equals(type)
                            || "copy-files".equals(type)) {
                        return true;
                    }
                }
            }
        } catch (Exception ex) {  // noqa: BLE001
            // 解析失败按普通派生处理
        }
        return false;
    }

    private String buildProvenance(Dataset src, DatasetTransformTask task) {
        Map<String, Object> p = new LinkedHashMap<>();
        p.put("derivedFromDatasetId", String.valueOf(src.getId()));
        p.put("derivedFromVersion", src.getVersion());
        p.put("transformReport", task.getOutputPrefix() + "_transform/" + task.getId() + "/report.json");
        p.put("ops", task.getOpsJson());
        try {
            return objectMapper.writeValueAsString(p);
        } catch (Exception ex) {  // noqa: BLE001
            return null;
        }
    }

    private String readReport(DatasetTransformTask task, String outputUri) {
        if (outputUri == null || outputUri.isBlank()) {
            return null;
        }
        String base = outputUri.endsWith("/") ? outputUri
                : outputUri.substring(0, outputUri.lastIndexOf('/') + 1);
        String uri = base + "_transform/" + task.getId() + "/report.json";
        String raw = readUri(uri);
        if (raw != null) {
            return raw;
        }
        // 旧数据兼容
        return readUri(base + "_transform_report.json");
    }

    private String readUri(String uri) {
        try {
            String[] parsed = MinioTemplate.parseUri(uri);
            try (InputStream in = minioTemplate.getObject(parsed[0], parsed[1])) {
                return new String(in.readAllBytes(), java.nio.charset.StandardCharsets.UTF_8);
            }
        } catch (Exception ex) {  // noqa: BLE001
            return null;
        }
    }

    private static long parseId(String taskId) {
        return Long.parseLong(taskId);
    }
}
