/*
 * AI-MaaS - AI Model as a Service Platform
 * Copyright (c) 2026 清如许 <solomonxu@163.com>
 * SPDX-License-Identifier: Apache-2.0
 */

package com.maas.basemodel.app.handler;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.maas.basemodel.app.support.ModelAssetTransitionService;
import com.maas.basemodel.app.service.ModelAssetScanStageService;
import com.maas.basemodel.app.support.AssetScanEventPublisher;
import com.maas.basemodel.app.support.ModelAssetEventPort;
import com.maas.basemodel.domain.entity.ModelAssetScanTask;
import com.maas.basemodel.domain.entity.ModelAssetVariant;
import com.maas.basemodel.domain.repository.ModelAssetScanTaskRepository;
import com.maas.basemodel.domain.repository.ModelAssetVariantRepository;
import com.maas.basemodel.domain.vo.AssetScanEvent;
import com.maas.basemodel.domain.vo.AssetScanStatus;
import com.maas.basemodel.domain.vo.AssetVariantStatus;
import com.maas.basemodel.domain.vo.LicenseDecision;
import com.maas.basemodel.domain.port.LicensePolicyPort;
import com.maas.common.minio.MinioTemplate;
import com.maas.common.runtime.ws.WsPayloads;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.stereotype.Component;

import java.io.InputStream;
import java.time.OffsetDateTime;
import java.util.Map;

/**
 * 基模收尾扫描任务消息处理（model-scanner）：ACK/PROGRESS/RESULT/ERROR。
 *
 * <p>RESULT 时从报告 JSON（{@code _scan_report.json}）回填变体资产。</p>
 */
@Component
public class ModelAssetScanMessageHandler {

    private static final Logger log = LoggerFactory.getLogger(ModelAssetScanMessageHandler.class);

    private final ModelAssetScanTaskRepository scanTaskRepository;
    private final ModelAssetVariantRepository variantRepository;
    private final ModelAssetTransitionService transitions;
    private final MinioTemplate minioTemplate;
    private final ObjectMapper objectMapper;
    private final LicensePolicyPort licensePolicy;
    private final ModelAssetEventPort eventPort;
    private final ModelAssetScanStageService stageService;
    private final AssetScanEventPublisher scanEventPublisher;
    private final com.maas.basemodel.app.service.BaseModelClassificationService classificationService;

    public ModelAssetScanMessageHandler(ModelAssetScanTaskRepository scanTaskRepository,
                                        ModelAssetVariantRepository variantRepository,
                                        ModelAssetTransitionService transitions,
                                        MinioTemplate minioTemplate,
                                        ObjectMapper objectMapper,
                                        LicensePolicyPort licensePolicy,
                                        ModelAssetEventPort eventPort,
                                        ModelAssetScanStageService stageService,
                                        AssetScanEventPublisher scanEventPublisher,
                                        com.maas.basemodel.app.service.BaseModelClassificationService classificationService) {
        this.scanTaskRepository = scanTaskRepository;
        this.variantRepository = variantRepository;
        this.transitions = transitions;
        this.minioTemplate = minioTemplate;
        this.objectMapper = objectMapper;
        this.licensePolicy = licensePolicy;
        this.eventPort = eventPort;
        this.stageService = stageService;
        this.scanEventPublisher = scanEventPublisher;
        this.classificationService = classificationService;
    }

    /** TASK_ACK。 */
    public void onAck(String taskId, WsPayloads.TaskAck payload) {
        long id = parseId(taskId);
        if (scanTaskRepository.findById(id).isEmpty()) {
            return;
        }
        if (payload.accepted()) {
            java.util.Map<String, Object> sets = new java.util.HashMap<>();
            sets.put("started_at", OffsetDateTime.now());
            sets.put("error_message", null);
            transitions.transition(id, AssetScanEvent.ACCEPT, sets, "system", null);
        } else {
            transitions.transition(id, AssetScanEvent.FAIL,
                    Map.of("error_message", "scanner rejected: " + payload.reason(),
                            "finished_at", OffsetDateTime.now()), "system", null);
        }
    }

    /** TASK_PROGRESS。 */
    public void onProgress(String taskId, WsPayloads.TaskProgress payload) {
        long id = parseId(taskId);
        var task = scanTaskRepository.findById(id).orElse(null);
        if (task == null) {
            return;
        }
        if (task.isTerminal()) {
            return;
        }
        task = acceptIfPending(id, task);
        String variant = payload.metrics() == null ? null : payload.metrics().path("variant").asText(null);
        stageService.recordPhase(id, variant, payload.phase());
        String detail = "progress=" + payload.progress() + "%";
        transitions.transition(id, AssetScanEvent.PROGRESS,
                Map.of("progress", payload.progress()), "system", detail, variant, payload.phase());
        scanEventPublisher.publish(task, variant, payload.phase());
    }

    /** 自愈：收到进度/结果但状态仍 pending（ACK 丢失/乱序）→ 先 ACCEPT（pending→running）。 */
    private ModelAssetScanTask acceptIfPending(long id, ModelAssetScanTask task) {
        if (task != null && task.getStatus() == AssetScanStatus.PENDING) {
            transitions.transition(id, AssetScanEvent.ACCEPT,
                    Map.of("started_at", OffsetDateTime.now()), "system",
                    "auto accept (ack lost/out-of-order)");
            return scanTaskRepository.findById(id).orElse(task);
        }
        return task;
    }

    /** TASK_RESULT：无论聚合状态先回填变体，再按报告判定任务终态。 */
    public void onResult(String taskId, WsPayloads.TaskResult payload) {
        long id = parseId(taskId);
        var task = scanTaskRepository.findById(id).orElse(null);
        if (task == null || task.isTerminal()) {
            return;
        }
        task = acceptIfPending(id, task);
        ScanOutcome outcome = upsertVariants(task.getBaseModelId(), task.getRevision(),
                payload.outputUri());
        stageService.closeTask(id);
        if (outcome.count == 0) {
            // 无可用报告（基础设施级问题）→ 任务失败，便于重试
            transitions.transition(id, AssetScanEvent.FAIL,
                    Map.of("error_message", "scanner 未返回可用报告 (status=" + payload.status() + ")",
                            "finished_at", OffsetDateTime.now()), "system", null);
            scanTaskRepository.findById(id).ifPresent(scanEventPublisher::publish);
            log.warn("[HUB ASSET SCAN RESULT] taskId={} no report status={} state->failed",
                    taskId, payload.status());
            return;
        }
        java.util.Map<String, Object> sets = new java.util.LinkedHashMap<>();
        sets.put("progress", 100);
        sets.put("finished_at", OffsetDateTime.now());
        sets.put("summary_json", outcome.summaryJson);
        sets.put("error_message", outcome.errorMessage);
        sets.put("report_uri", payload.outputUri());
        transitions.transition(id, AssetScanEvent.COMPLETE, sets, "system",
                "variants=" + outcome.count);
        scanTaskRepository.findById(id).ifPresent(scanEventPublisher::publish);
        log.info("[HUB ASSET SCAN RESULT] taskId={} variants={} failed={} report={}",
                taskId, outcome.count, outcome.failedVariants.size(), payload.outputUri());
    }

    /** TASK_ERROR。 */
    public void onError(String taskId, WsPayloads.TaskError payload) {
        long id = parseId(taskId);
        if (scanTaskRepository.findById(id).isEmpty()) {
            return;
        }
        stageService.closeTask(id);
        transitions.transition(id, AssetScanEvent.FAIL,
                Map.of("error_message", payload.code() + ": " + payload.message(),
                        "finished_at", OffsetDateTime.now()), "system", null);
        scanTaskRepository.findById(id).ifPresent(scanEventPublisher::publish);
    }

    /**
     * 重放回填：按任务从其存储前缀读取 {@code _scan_report.json} 重新回填变体与汇总。
     *
     * <p>用于修复后回填历史失败任务（不改变任务状态；幂等事件避免重复）。</p>
     */
    public java.util.Map<String, Object> replay(Long taskId) {
        ModelAssetScanTask task = scanTaskRepository.findById(taskId)
                .orElseThrow(() -> new com.maas.common.core.exception.BizException(
                        com.maas.common.core.error.ErrorCode.NOT_FOUND, "扫描任务不存在: " + taskId));
        String prefix = task.getStoragePrefix();
        if (prefix == null || prefix.isBlank()) {
            throw new com.maas.common.core.exception.BizException(
                    com.maas.common.core.error.ErrorCode.INVALID_PARAM, "任务缺少 storagePrefix: " + taskId);
        }
        String reportUri = task.getReportUri();
        if (reportUri == null || reportUri.isBlank()) {
            String p = prefix.endsWith("/") ? prefix : prefix + "/";
            reportUri = p + "_scan_report.json";   // 回退：最新别名
        }
        ScanOutcome outcome = upsertVariants(task.getBaseModelId(), task.getRevision(), reportUri);
        if (outcome.count > 0 && task.getStatus() != null) {
            java.util.Map<String, Object> sets = new java.util.LinkedHashMap<>();
            sets.put("summary_json", outcome.summaryJson);
            sets.put("error_message", outcome.errorMessage);
            scanTaskRepository.casUpdate(taskId, task.getStatus().wire(),
                    task.getVersion() == null ? 0 : task.getVersion(), sets);
        }
        java.util.Map<String, Object> out = new java.util.LinkedHashMap<>();
        out.put("taskId", String.valueOf(taskId));
        out.put("count", outcome.count);
        out.put("summary", outcome.summary);
        out.put("errorMessage", outcome.errorMessage);
        log.info("[HUB ASSET SCAN REPLAY] taskId={} count={} report={}", taskId, outcome.count, reportUri);
        return out;
    }

    /** 读取报告 JSON 并 upsert 变体资产；返回处理结果（数量/汇总/错误）。 */
    private ScanOutcome upsertVariants(Long baseModelId, String revision, String reportUri) {
        ScanOutcome outcome = new ScanOutcome();
        if (reportUri == null || reportUri.isBlank()) {
            return outcome;
        }
        java.util.List<String> failures = new java.util.ArrayList<>();
        java.util.Set<String> seen = new java.util.HashSet<>();
        String[] archHint = new String[1];
        try {
            String[] parsed = MinioTemplate.parseUri(reportUri);
            try (InputStream in = minioTemplate.getObject(parsed[0], parsed[1])) {
                JsonNode root = objectMapper.readTree(in);
                for (JsonNode node : root.path("variants")) {
                    String variant = node.path("variant").asText("");
                    if (variant.isBlank()) {
                        continue;
                    }
                    seen.add(variant);
                    if (archHint[0] == null) {
                        archHint[0] = node.path("architecture").path("arch").asText(null);
                    }
                    AssetVariantStatus status = upsertVariant(baseModelId, revision, node, reportUri);
                    outcome.count += 1;
                    outcome.summary.merge(status.wire(), 1, Integer::sum);
                    if (status == AssetVariantStatus.FAILED) {
                        failures.add(variant + ": " + errorText(node));
                    }
                }
            }
        } catch (Exception ex) {  // noqa: BLE001
            log.warn("[HUB ASSET SCAN RESULT] read report failed uri={}: {}", reportUri, ex.getMessage());
            return new ScanOutcome();
        }
        // 对账：本次报告未出现的变体（如旧 default 拆分后残留）软删除
        int removed = variantRepository.deleteMissing(baseModelId, revision, seen);
        if (removed > 0) {
            log.info("[HUB ASSET SCAN RECONCILE] baseModelId={} revision={} removed={} kept={}",
                    baseModelId, revision, removed, seen.size());
        }
        outcome.summary.put("total", outcome.count);
        // 扫描兜底：依据架构补齐基模模态/任务类型（仅缺失时）
        try {
            classificationService.classifyByHint(baseModelId, archHint[0]);
        } catch (Exception ex) {  // noqa: BLE001
            log.debug("[HUB ASSET SCAN CLASSIFY] baseModelId={} failed: {}", baseModelId, ex.getMessage());
        }
        try {
            outcome.summaryJson = objectMapper.writeValueAsString(outcome.summary);
        } catch (Exception ex) {  // noqa: BLE001
            log.debug("[HUB ASSET SCAN RESULT] summary serialize failed: {}", ex.getMessage());
        }
        if (!failures.isEmpty()) {
            String joined = String.join("; ", failures);
            outcome.failedVariants.addAll(failures);
            outcome.errorMessage = failures.size() + " 个变体失败: " + truncate(joined, 900);
        }
        return outcome;
    }

    /** 非 ready 变体的主原因 JSON；ready 返回 null。 */
    private String reasonJson(AssetVariantStatus status, JsonNode node) {
        if (status == AssetVariantStatus.READY) {
            return null;
        }
        if (status == AssetVariantStatus.BLOCKED) {
            String match = node.path("license").path("matchType").asText("");
            String msg = "许可策略阻止" + (match.isBlank() ? "" : "（" + match + "）");
            return "{\"code\":\"license_blocked\",\"severity\":\"high\","
                    + "\"message\":\"" + msg + "\",\"source\":\"license\"}";
        }
        JsonNode primary = node.get("primaryReason");
        if (primary != null && !primary.isNull()) {
            return json(primary);
        }
        if (status == AssetVariantStatus.WARN) {
            String match = node.path("license").path("matchType").asText("");
            String msg = match.isBlank() ? "待人工确认" : "许可匹配（" + match + "）需人工确认";
            return "{\"code\":\"license_unmatched\",\"severity\":\"warn\","
                    + "\"message\":\"" + msg + "\",\"source\":\"license\"}";
        }
        return "{\"code\":\"scan_check_failed\",\"severity\":\"error\","
                + "\"message\":\"" + status.wire() + "\",\"source\":\"variant\"}";
    }

    private AssetVariantStatus upsertVariant(Long baseModelId, String revision, JsonNode node,
                                             String reportUri) {
        String variant = node.path("variant").asText("");
        ModelAssetVariant v = variantRepository.findByKey(baseModelId, revision, variant)
                .orElseGet(ModelAssetVariant::new);
        String fromWire = v.getStatus() == null ? null : v.getStatus().wire();
        v.setBaseModelId(baseModelId);
        v.setRevision(revision);
        v.setVariant(variant);
        v.setStoragePrefix(node.path("storagePrefix").asText(v.getStoragePrefix()));
        String statusWire = node.path("status").asText(null);
        String disposition = node.path("disposition").asText(null);
        AssetVariantStatus scannerStatus;
        try {
            scannerStatus = statusWire == null ? AssetVariantStatus.READY
                    : AssetVariantStatus.fromWire(statusWire);
        } catch (IllegalArgumentException ignored) {
            scannerStatus = AssetVariantStatus.READY;
        }
        boolean scannerWarn = scannerStatus == AssetVariantStatus.WARN;
        // 合规策略覆盖：仅对结构校验通过的变体应用白/黑名单；不把 warn 降级为 ready
        if (scannerStatus == AssetVariantStatus.READY || scannerStatus == AssetVariantStatus.WARN) {
            LicenseDecision decision = licensePolicy.evaluate(
                    node.path("license").path("matchType").asText(null));
            switch (decision) {
                case BLOCK -> {
                    scannerStatus = AssetVariantStatus.BLOCKED;
                    disposition = "block";
                }
                case ALLOW -> {
                    if (!scannerWarn) {
                        scannerStatus = AssetVariantStatus.READY;
                        disposition = "allow";
                    }
                }
                default -> {
                    scannerStatus = AssetVariantStatus.WARN;
                    disposition = "warn";
                }
            }
        } else if (disposition == null) {
            disposition = "block";
        }
        v.setStatus(scannerStatus);
        v.setReasonJson(reasonJson(scannerStatus, node));
        v.setDisposition(disposition);
        v.setRole(node.path("role").asText("model"));
        v.setArchitectureJson(json(node.get("architecture")));
        v.setQuantizationJson(json(node.get("quantization")));
        v.setLicenseJson(json(node.get("license")));
        v.setProvenanceJson(json(node.get("provenanceKit")));
        v.setCompatibilityJson(json(node.get("compatibility")));
        v.setSecurityJson(json(node.get("security")));
        v.setChecksJson(json(node.get("checks")));
        v.setErrorJson(json(node.get("error")));
        v.setErrorMessage(scannerStatus == AssetVariantStatus.FAILED ? errorText(node) : null);
        v.setReportUri(node.path("reportUri").asText(reportUri));
        long totalSize = 0L;
        JsonNode files = node.path("files");
        if (files.isArray()) {
            for (JsonNode f : files) {
                totalSize += f.path("size").asLong(0);
            }
        }
        v.setSizeBytes(totalSize);
        EntryPoint entry = selectEntry(variant, files);
        v.setEntryPath(entry == null ? null : entry.path());
        v.setEntryDigest(entry == null ? null : entry.digest());
        // 新一次扫描结论覆盖旧的合规确认（重新求确认）
        v.setAckedAt(null);
        v.setAckedBy(null);
        v.setAckNote(null);
        if (v.getId() == null) {
            variantRepository.save(v);
        } else {
            variantRepository.update(v);
        }
        appendVariantEvent(baseModelId, revision, variant, fromWire, scannerStatus.wire(), reportUri);
        return scannerStatus;
    }

    /**
     * 选择变体入口文件：优先文件名（不含扩展名）与变体名一致；
     * 若报告只有一个 safetensors，则回退为该文件。
     */
    private static EntryPoint selectEntry(String variant, JsonNode files) {
        if (files == null || !files.isArray()) {
            return null;
        }
        JsonNode single = null;
        int weights = 0;
        for (JsonNode f : files) {
            String path = f.path("path").asText("");
            if (!path.toLowerCase().endsWith(".safetensors")) {
                continue;
            }
            weights++;
            if (single == null) {
                single = f;
            }
            String name = path.substring(path.lastIndexOf('/') + 1);
            String stem = name.substring(0, name.length() - ".safetensors".length());
            if (stem.equalsIgnoreCase(variant)) {
                return entry(f, path);
            }
        }
        return weights == 1 ? entry(single, single.path("path").asText("")) : null;
    }

    private static EntryPoint entry(JsonNode file, String path) {
        if (file == null || path == null || path.isBlank()) {
            return null;
        }
        String digest = file.path("sha256").asText("");
        return new EntryPoint(path, digest.isBlank() ? null : digest);
    }

    /** 变体入口文件。 */
    private record EntryPoint(String path, String digest) {
    }

    /** 从报告节点提取可读错误信息（结构化 error 优先，否则首个失败校验项）。 */
    private String errorText(JsonNode node) {
        JsonNode err = node.get("error");
        if (err != null && !err.isNull() && err.path("message").asText("").length() > 0) {
            return truncate(err.path("message").asText(), 400);
        }
        for (JsonNode c : node.path("checks")) {
            if (!c.path("ok").asBoolean(true)) {
                return truncate(c.path("detail").asText("校验未通过"), 400);
            }
        }
        return "校验未通过";
    }

    private static String truncate(String text, int limit) {
        if (text == null) {
            return null;
        }
        return text.length() <= limit ? text : text.substring(0, limit) + "…";
    }

    /** 变体回填结果：数量 + 状态汇总 + 失败信息。 */
    private static final class ScanOutcome {
        private int count;
        private String summaryJson;
        private String errorMessage;
        private final java.util.List<String> failedVariants = new java.util.ArrayList<>();
        private final java.util.Map<String, Integer> summary = new java.util.LinkedHashMap<>();

        private ScanOutcome() {
            summary.put("total", 0);
            summary.put("ready", 0);
            summary.put("warn", 0);
            summary.put("failed", 0);
            summary.put("quarantined", 0);
            summary.put("blocked", 0);
        }
    }

    /** 变体状态事件（幂等 eventId = UUID(nameUUID)，重复回填不产生重复事件）。 */
    private void appendVariantEvent(Long baseModelId, String revision, String variant,
                                    String fromWire, String toWire, String reportUri) {
        String seed = baseModelId + ":" + revision + ":" + variant + ":" + toWire + ":" + reportUri;
        String eventId = java.util.UUID.nameUUIDFromBytes(seed.getBytes(java.nio.charset.StandardCharsets.UTF_8)).toString();
        eventPort.append(null, variant, "variant_" + toWire, fromWire, toWire, "scanner",
                "report=" + reportUri, eventId);
    }

    private String json(JsonNode node) {
        if (node == null || node.isMissingNode() || node.isNull()) {
            return null;
        }
        try {
            return objectMapper.writeValueAsString(node);
        } catch (Exception ex) {  // noqa: BLE001
            return node.toString();
        }
    }

    private static long parseId(String taskId) {
        return Long.parseLong(taskId);
    }
}
