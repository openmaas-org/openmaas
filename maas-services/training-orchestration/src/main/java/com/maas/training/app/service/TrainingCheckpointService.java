/*
 * AI-MaaS - AI Model as a Service Platform
 * Copyright (c) 2026 清如许 <solomonxu@163.com>
 * SPDX-License-Identifier: Apache-2.0
 */

package com.maas.training.app.service;

import com.baomidou.mybatisplus.core.conditions.query.LambdaQueryWrapper;
import com.baomidou.mybatisplus.core.toolkit.IdWorker;
import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.node.ArrayNode;
import com.fasterxml.jackson.databind.node.ObjectNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.maas.common.core.tenant.TenantContext;
import com.maas.common.minio.MinioTemplate;
import com.maas.training.adapter.web.dto.TrainingCheckpointResponse;
import com.maas.training.app.support.OutputPrefixResolver;
import com.maas.training.domain.entity.TrainingJob;
import com.maas.training.domain.repository.TrainingJobRepository;
import com.maas.training.infrastructure.persistence.mapper.CheckpointMapper;
import com.maas.training.infrastructure.persistence.po.CheckpointPO;
import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.node.ArrayNode;
import com.fasterxml.jackson.databind.node.ObjectNode;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.io.InputStream;
import java.time.OffsetDateTime;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.TreeMap;

/**
 * 训练检查点：**DB 优先**查询 + 运行时事件上报落库 + 旧产物扫描回填。
 *
 * <p>分层：app。输出前缀经 {@link OutputPrefixResolver} 统一解析（不再使用 jobId 目录）。</p>
 */
@Service
public class TrainingCheckpointService {

    private static final Logger log = LoggerFactory.getLogger(TrainingCheckpointService.class);
    private static final String MANIFEST = "_checkpoint_manifest.json";

    private final TrainingJobRepository jobRepository;
    private final CheckpointMapper mapper;
    private final MinioTemplate minioTemplate;
    private final ObjectMapper objectMapper;
    private final OutputPrefixResolver prefixResolver;
    private final String bucket;

    public TrainingCheckpointService(TrainingJobRepository jobRepository,
                                     CheckpointMapper mapper,
                                     MinioTemplate minioTemplate,
                                     ObjectMapper objectMapper,
                                     OutputPrefixResolver prefixResolver,
                                     @Value("${maas.storage.artifact-bucket:maas-artifacts}") String bucket) {
        this.jobRepository = jobRepository;
        this.mapper = mapper;
        this.minioTemplate = minioTemplate;
        this.objectMapper = objectMapper;
        this.prefixResolver = prefixResolver;
        this.bucket = bucket;
    }

    /**
     * 列举检查点（DB，step 倒序）。
     *
     * @param jobId 任务 ID
     * @return 检查点列表
     */
    public List<TrainingCheckpointResponse> list(Long jobId) {
        requireJob(jobId);
        return mapper.selectList(new LambdaQueryWrapper<CheckpointPO>()
                        .eq(CheckpointPO::getJobId, jobId)
                        .orderByDesc(CheckpointPO::getStep))
                .stream().map(this::toResponse).toList();
    }

    /** 回填结果。 */
    public record SyncSummary(int scanned, int inserted, int updated, int stale,
                              int valid, int staleTotal) {
    }

    /**
     * 从对象存储扫描检查点目录并幂等回填 DB（兼容历史产物）。
     *
     * @param jobId 任务 ID
     * @return 统计
     */
    @Transactional
    public SyncSummary sync(Long jobId) {
        TrainingJob job = requireJob(jobId);
        long tenantId = TenantContext.getTenantId();
        String root = prefixResolver.objectPrefix(job, tenantId) + "/checkpoints/";
        Map<Integer, List<MinioTemplate.ObjectEntry>> byStep = new TreeMap<>();
        var listed = minioTemplate.listObjects(bucket, root);
        log.info("[CKPT SYNC] bucket={} root={} objects={}", bucket, root, listed.size());
        for (MinioTemplate.ObjectEntry entry : listed) {
            String rest = entry.objectKey().substring(root.length());
            int slash = rest.indexOf('/');
            if (slash <= 0 || !rest.startsWith("step_")) {
                continue;
            }
            try {
                int step = Integer.parseInt(rest.substring("step_".length(), slash));
                byStep.computeIfAbsent(step, k -> new ArrayList<>()).add(entry);
            } catch (NumberFormatException ignored) {
                // 非 step_ 目录忽略
            }
        }
        int inserted = 0;
        int updated = 0;
        for (Map.Entry<Integer, List<MinioTemplate.ObjectEntry>> e : byStep.entrySet()) {
            int step = e.getKey();
            List<MinioTemplate.ObjectEntry> entries = e.getValue();
            long size = entries.stream().mapToLong(MinioTemplate.ObjectEntry::size).sum();
            MinioTemplate.ObjectEntry manifestEntry = entries.stream()
                    .filter(x -> x.objectKey().endsWith(MANIFEST)).findFirst().orElse(null);
            JsonNode manifest = manifestEntry == null ? null : readJson(manifestEntry.objectKey());
            // 以对象存储实际内容覆盖 manifest.files，兼容历史上传半成品/旧 manifest。
            if (manifest != null && manifest.isObject()) {
                ObjectNode merged = ((ObjectNode) manifest).deepCopy();
                ArrayNode actual = objectMapper.createArrayNode();
                String stepPrefix = root + "step_" + step + "/";
                for (MinioTemplate.ObjectEntry entry : entries) {
                    if (entry.objectKey().startsWith(stepPrefix)) {
                        actual.add(entry.objectKey().substring(stepPrefix.length()));
                    }
                }
                merged.set("files", actual);
                manifest = merged;
            }
            String uri = "s3://" + bucket + "/" + root + "step_" + step + "/";
            boolean isNew = upsert(jobId, tenantId, step,
                    manifest == null ? null : manifest.path("epoch").asDouble(),
                    uri, size, entries.size(),
                    manifest == null ? null : text(manifest, "sha256"),
                    manifest == null ? null : text(manifest, "device"),
                    manifest == null ? null : manifest.toString(), "scan");
            if (isNew) {
                inserted++;
            } else {
                updated++;
            }
        }
        StaleChange staleChange = reconcileStale(jobId, byStep.keySet());
        Integer latestStep = byStep.isEmpty() ? null : ((TreeMap<Integer, List<MinioTemplate.ObjectEntry>>) byStep).lastKey();
        updateJobPointer(job, latestStep == null ? null
                : "s3://" + bucket + "/" + root + "step_" + latestStep + "/");
        int staleTotal = Math.toIntExact(mapper.selectCount(new LambdaQueryWrapper<CheckpointPO>()
                .eq(CheckpointPO::getJobId, jobId)
                .eq(CheckpointPO::getStale, true)));
        log.info("[CKPT SYNC] job={} steps={} inserted={} updated={} staleMarked={} staleUnmarked={} staleTotal={}",
                jobId, byStep.size(), inserted, updated, staleChange.marked(), staleChange.unmarked(), staleTotal);
        return new SyncSummary(byStep.size(), inserted, updated, staleChange.marked(),
                byStep.size(), staleTotal);
    }

    /**
     * 运行时上报（phase=checkpoint）→ 幂等 upsert，并刷新任务最近检查点。
     *
     * @param jobIdStr 任务 ID
     * @param metrics  指标（step/epoch/uri/sizeBytes/fileCount/checksum/device/manifest）
     */
    @Transactional
    public void upsertFromEvent(String jobIdStr, JsonNode metrics) {
        if (metrics == null || metrics.isNull()) {
            return;
        }
        Long jobId;
        try {
            jobId = Long.parseLong(jobIdStr);
        } catch (NumberFormatException ex) {
            return;
        }
        TrainingJob job = jobRepository.findById(jobId).orElse(null);
        if (job == null) {
            return;
        }
        int step = metrics.path("step").asInt(0);
        String uri = text(metrics, "uri");
        if (step <= 0 || uri == null) {
            return;
        }
        upsert(jobId, TenantContext.getTenantId(), step,
                metrics.has("epoch") ? metrics.path("epoch").asDouble() : null,
                uri,
                metrics.has("sizeBytes") ? metrics.path("sizeBytes").asLong(0)
                        : metrics.path("size_bytes").asLong(0),
                metrics.has("fileCount") ? metrics.path("fileCount").asInt(0)
                        : metrics.path("file_count").asInt(0),
                text(metrics, "checksum"), text(metrics, "device"),
                text(metrics, "manifest"), "runtime");
        updateJobPointer(job, uri);
    }

    // ---- 内部 ----

    private boolean upsert(Long jobId, long tenantId, int step, Double epoch, String uri,
                           long size, int files, String checksum, String device,
                           String manifest, String source) {
        CheckpointPO existing = mapper.selectOne(new LambdaQueryWrapper<CheckpointPO>()
                .eq(CheckpointPO::getJobId, jobId).eq(CheckpointPO::getStep, step).last("limit 1"));
        OffsetDateTime now = OffsetDateTime.now();
        CheckpointPO po = existing == null ? new CheckpointPO() : existing;
        if (existing == null) {
            po.setId(IdWorker.getId());
            po.setTenantId(tenantId);
            po.setJobId(jobId);
            po.setStep(step);
            po.setCreatedAt(now);
            po.setSource(source);
        }
        if (epoch != null) {
            po.setEpoch(epoch);
        }
        po.setUri(uri);
        po.setSizeBytes(size);
        po.setFileCount(files);
        if (checksum != null) {
            po.setChecksum(checksum);
        }
        if (device != null) {
            po.setDevice(device);
        }
        if (manifest != null) {
            po.setManifestJson(manifest);
        }
        po.setStale(false);
        po.setUpdatedAt(now);
        if (existing == null) {
            mapper.insert(po);
            return true;
        }
        mapper.updateById(po);
        return false;
    }

    /** stale 状态变化统计。 */
    private record StaleChange(int marked, int unmarked) {
    }

    /** 对账 stale：存储存在则清除 stale，缺失则标记 stale。 */
    private StaleChange reconcileStale(Long jobId, java.util.Set<Integer> steps) {
        List<CheckpointPO> rows = mapper.selectList(new LambdaQueryWrapper<CheckpointPO>()
                .eq(CheckpointPO::getJobId, jobId));
        int marked = 0;
        int unmarked = 0;
        OffsetDateTime now = OffsetDateTime.now();
        for (CheckpointPO row : rows) {
            boolean present = steps.contains(row.getStep());
            if (present && Boolean.TRUE.equals(row.getStale())) {
                row.setStale(false);
                row.setUpdatedAt(now);
                mapper.updateById(row);
                unmarked++;
            } else if (!present && !Boolean.TRUE.equals(row.getStale())) {
                row.setStale(true);
                row.setUpdatedAt(now);
                mapper.updateById(row);
                marked++;
            }
        }
        return new StaleChange(marked, unmarked);
    }

    /**
     * 清理某任务的全部失效检查点记录，并修复 latest 指针。
     *
     * @param jobId 任务 ID
     * @return 删除数量
     */
    @Transactional
    public int cleanupStale(Long jobId) {
        requireJob(jobId);
        int deleted = mapper.delete(new LambdaQueryWrapper<CheckpointPO>()
                .eq(CheckpointPO::getJobId, jobId)
                .eq(CheckpointPO::getStale, true));
        recalcJobPointer(jobId);
        log.info("[CKPT CLEANUP] job={} deleted={}", jobId, deleted);
        return deleted;
    }

    /**
     * 清理早于截止时间的失效检查点（供 TTL 调度器使用）。
     *
     * @param cutoff 截止时间
     * @return 删除数量
     */
    @Transactional
    public int cleanupStaleBefore(OffsetDateTime cutoff) {
        List<CheckpointPO> rows = mapper.selectList(new LambdaQueryWrapper<CheckpointPO>()
                .eq(CheckpointPO::getStale, true)
                .lt(CheckpointPO::getUpdatedAt, cutoff));
        if (rows.isEmpty()) {
            return 0;
        }
        java.util.Set<Long> jobIds = new java.util.LinkedHashSet<>();
        rows.forEach(r -> jobIds.add(r.getJobId()));
        mapper.deleteBatchIds(rows.stream().map(CheckpointPO::getId).toList());
        jobIds.forEach(this::recalcJobPointer);
        log.info("[CKPT CLEANUP] ttl deleted={} jobs={}", rows.size(), jobIds.size());
        return rows.size();
    }

    /** 按剩余有效检查点重算 latest 指针；无有效项则清空。 */
    private void recalcJobPointer(Long jobId) {
        TrainingJob job = jobRepository.findById(jobId).orElse(null);
        if (job == null) {
            return;
        }
        CheckpointPO latest = mapper.selectOne(new LambdaQueryWrapper<CheckpointPO>()
                .eq(CheckpointPO::getJobId, jobId)
                .eq(CheckpointPO::getStale, false)
                .orderByDesc(CheckpointPO::getStep)
                .last("limit 1"));
        updateJobPointer(job, latest == null ? null : latest.getUri());
    }

    private void updateJobPointer(TrainingJob job, String uri) {
        String next = uri == null || uri.isBlank() ? null : uri;
        if (java.util.Objects.equals(next, job.getCheckpointPath())) {
            return;
        }
        job.setCheckpointPath(next);
        jobRepository.update(job);
    }

    private JsonNode readJson(String key) {
        try (InputStream in = minioTemplate.getObject(bucket, key)) {
            return in == null ? null : objectMapper.readTree(in);
        } catch (Exception ex) {  // noqa: BLE001 - 清单缺失/损坏忽略
            log.warn("[CKPT SYNC] read manifest failed key={}: {}", key, ex.getMessage());
            return null;
        }
    }

    private TrainingJob requireJob(Long jobId) {
        return jobRepository.findById(jobId)
                .orElseThrow(() -> new com.maas.common.core.exception.BizException(
                        com.maas.common.core.error.ErrorCode.NOT_FOUND, "训练任务不存在"));
    }

    private static String text(JsonNode node, String field) {
        JsonNode v = node == null ? null : node.path(field);
        return v == null || v.isNull() || v.asText().isBlank() ? null : v.asText();
    }

    /** 从 manifest_json 提取文件列表（缺失/损坏返回空）。 */
    private java.util.List<String> manifestFiles(String manifestJson) {
        if (manifestJson == null || manifestJson.isBlank()) {
            return java.util.List.of();
        }
        try {
            JsonNode files = objectMapper.readTree(manifestJson).path("files");
            java.util.List<String> out = new java.util.ArrayList<>();
            if (files.isArray()) {
                files.forEach(f -> out.add(f.asText()));
            }
            return out;
        } catch (Exception ignored) {
            return java.util.List.of();
        }
    }

    private TrainingCheckpointResponse toResponse(CheckpointPO po) {
        JsonNode manifest = manifestNode(po.getManifestJson());
        java.util.List<String> files = manifestFiles(po.getManifestJson());
        boolean optimizerFile = hasFile(files, "optimizer.pt") || hasFile(files, "optimizer.bin")
                || hasFile(files, "training_state.pt");
        String kind = text(manifest, "checkpointKind");
        if (kind == null) {
            // 兼容旧 manifest：按文件推断，避免把 HF Trainer 完整检查点误标为仅权重。
            kind = optimizerFile ? "hf-trainer" : "weights-only";
        }
        Boolean hasOptimizer = manifest.has("hasOptimizer")
                ? manifest.path("hasOptimizer").asBoolean() : optimizerFile;
        String resumeMode = text(manifest, "resumeMode");
        if (resumeMode == null) {
            resumeMode = optimizerFile ? "full" : "weights";
        }
        return new TrainingCheckpointResponse(po.getStep(), po.getUri(), po.getSizeBytes(),
                po.getFileCount(), po.getUpdatedAt() == null ? po.getCreatedAt() : po.getUpdatedAt(),
                po.getDevice(), po.getEpoch(), po.getChecksum(), po.getSource(),
                Boolean.TRUE.equals(po.getStale()), files,
                kind,
                manifest.has("stateFormatVersion") ? manifest.path("stateFormatVersion").asInt() : null,
                hasOptimizer,
                manifest.has("hasScheduler") ? manifest.path("hasScheduler").asBoolean()
                        : hasFile(files, "scheduler.pt"),
                manifest.has("hasScaler") ? manifest.path("hasScaler").asBoolean()
                        : hasFile(files, "scaler.pt"),
                manifest.has("optimizerBytes") ? manifest.path("optimizerBytes").asLong() : null,
                resumeMode,
                text(manifest, "strategy"));
    }

    private boolean hasFile(java.util.List<String> files, String name) {
        return files.stream().anyMatch(f -> f.equals(name) || f.endsWith("/" + name));
    }

    /** 解析 manifest JSON；缺失/损坏返回空对象。 */
    private JsonNode manifestNode(String manifestJson) {
        if (manifestJson == null || manifestJson.isBlank()) {
            return objectMapper.createObjectNode();
        }
        try {
            return objectMapper.readTree(manifestJson);
        } catch (Exception ex) {  // noqa: BLE001
            return objectMapper.createObjectNode();
        }
    }

}
