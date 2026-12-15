/*
 * AI-MaaS - AI Model as a Service Platform
 * Copyright (c) 2026 清如许 <solomonxu@163.com>
 * SPDX-License-Identifier: Apache-2.0
 */

package com.maas.basemodel.app.service;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.maas.basemodel.domain.entity.ModelAssetScanTask;
import com.maas.basemodel.domain.entity.ModelAssetVariant;
import com.maas.basemodel.domain.repository.ModelAssetScanTaskRepository;
import com.maas.basemodel.domain.repository.ModelAssetVariantRepository;
import com.maas.common.core.error.ErrorCode;
import com.maas.common.core.exception.BizException;
import com.maas.common.minio.MinioTemplate;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Service;

import java.io.InputStream;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/**
 * 收尾扫描详情聚合：报告 + 阶段耗时 + 事件 → 前端展示结构。
 *
 * <p>分层：app。</p>
 */
@Service
public class ModelAssetScanDetailService {

    private final ModelAssetVariantRepository variantRepository;
    private final ModelAssetScanTaskRepository scanTaskRepository;
    private final ModelAssetScanStageService stageService;
    private final MinioTemplate minioTemplate;
    private final ObjectMapper objectMapper;
    private final JdbcTemplate jdbcTemplate;

    public ModelAssetScanDetailService(ModelAssetVariantRepository variantRepository,
                                       ModelAssetScanTaskRepository scanTaskRepository,
                                       ModelAssetScanStageService stageService,
                                       MinioTemplate minioTemplate,
                                       ObjectMapper objectMapper,
                                       JdbcTemplate jdbcTemplate) {
        this.variantRepository = variantRepository;
        this.scanTaskRepository = scanTaskRepository;
        this.stageService = stageService;
        this.minioTemplate = minioTemplate;
        this.objectMapper = objectMapper;
        this.jdbcTemplate = jdbcTemplate;
    }

    /** 变体扫描详情。 */
    public Map<String, Object> detail(long variantId) {
        ModelAssetVariant variant = variantRepository.findById(variantId)
                .orElseThrow(() -> new BizException(ErrorCode.NOT_FOUND, "变体不存在: " + variantId));
        ModelAssetScanTask task = scanTaskRepository.findLatestByModel(variant.getBaseModelId())
                .orElse(null);
        JsonNode report = readReport(variant.getReportUri());
        Map<String, Integer> timings = stageTimings(task, variant.getVariant());

        Map<String, Object> out = new LinkedHashMap<>();
        out.put("variantId", String.valueOf(variantId));
        out.put("variant", variant.getVariant());
        out.put("status", variant.getStatus() == null ? null : variant.getStatus().wire());
        out.put("disposition", variant.getDisposition());
        out.put("reportUri", variant.getReportUri());
        out.put("storagePrefix", variant.getStoragePrefix());
        out.put("entryPath", variant.getEntryPath());
        out.put("entryDigest", variant.getEntryDigest());
        if (variant.getStoragePrefix() != null) {
            out.put("sbomUri", scanSibling(variant, "sbom.cdx.json", "_sbom.cdx.json"));
            out.put("provenanceUri", scanSibling(variant, "provenance.json", "_provenance.json"));
        }
        if (task != null) {
            Map<String, Object> t = new LinkedHashMap<>();
            t.put("id", String.valueOf(task.getId()));
            t.put("status", task.getStatus() == null ? null : task.getStatus().wire());
            t.put("progress", task.getProgress());
            t.put("startedAt", task.getStartedAt());
            t.put("finishedAt", task.getFinishedAt());
            t.put("errorMessage", task.getErrorMessage());
            t.put("summary", parseJson(task.getSummaryJson()));
            out.put("scanTask", t);
        }
        out.put("stages", buildStages(report, timings));
        out.put("checks", json(report == null ? null : report.get("checks")));
        out.put("errors", json(report == null ? null : report.get("errors")));
        out.put("warnings", json(report == null ? null : report.get("warnings")));
        out.put("error", json(report == null ? null : report.get("error")));
        out.put("reasons", json(report == null ? null : report.get("reasons")));
        out.put("primaryReason", json(report == null ? null : report.get("primaryReason")));
        out.put("security", json(report == null ? null : report.get("security")));
        out.put("files", json(report == null ? null : report.get("files")));
        out.put("architecture", json(report == null ? null : report.get("architecture")));
        out.put("quantization", json(report == null ? null : report.get("quantization")));
        out.put("license", json(report == null ? null : report.get("license")));
        out.put("compatibility", json(report == null ? null : report.get("compatibility")));
        out.put("meta", json(report == null ? null : report.get("meta")));
        out.put("sizeBytes", sumSize(report));
        return out;
    }

    /**
     * 某基模收尾扫描面板汇总（批量）：任务 + 事件 + 各变体 stages/安全/文件数。
     *
     * <p>一次请求取回，替代前端按变体逐个调用 scan-detail 的 N+1；变体报告并行读取。</p>
     */
    public Map<String, Object> batchSummary(long baseModelId, String revision) {
        ModelAssetScanTask task = scanTaskRepository.findLatestByModel(baseModelId).orElse(null);
        List<ModelAssetVariant> variants = variantRepository.listByModel(baseModelId, revision, 0);
        Map<String, Map<String, Integer>> timings = new LinkedHashMap<>();
        if (task != null) {
            for (Map<String, Object> row : stageService.listStagesForTask(task.getId())) {
                String variantKey = row.get("variant") == null ? "" : String.valueOf(row.get("variant"));
                Object d = row.get("duration_ms");
                if (d instanceof Number n) {
                    timings.computeIfAbsent(variantKey, k -> new LinkedHashMap<>())
                            .put(String.valueOf(row.get("phase")), n.intValue());
                }
            }
        }
        List<Map<String, Object>> items = variants.parallelStream().map(v -> {
            JsonNode report = readReport(v.getReportUri());
            Map<String, Object> m = new LinkedHashMap<>();
            m.put("variantId", String.valueOf(v.getId()));
            m.put("variant", v.getVariant());
            m.put("normalizedId", report == null ? null : report.path("normalizedId").asText(null));
            m.put("status", v.getStatus() == null ? null : v.getStatus().wire());
            m.put("disposition", v.getDisposition());
            m.put("role", v.getRole());
            m.put("awaitingAck", v.awaitingAck());
            m.put("errorMessage", v.getErrorMessage());
            m.put("sizeBytes", sumSize(report));
            m.put("stages", buildStages(report, timings.getOrDefault(v.getVariant(), Map.of())));
            JsonNode security = report == null ? null : report.get("security");
            m.put("securityLevel", security == null ? "skipped" : security.path("level").asText("skipped"));
            JsonNode reason = parseJsonNode(v.getReasonJson());
            m.put("reasonCode", reason == null ? null : reason.path("code").asText(null));
            m.put("reasonText", reason == null ? null : reason.path("message").asText(null));
            JsonNode lic = parseJsonNode(v.getLicenseJson());
            m.put("licenseMatchType", lic == null ? null : lic.path("matchType").asText(null));
            m.put("fileCount", report != null && report.path("files").isArray()
                    ? report.path("files").size() : 0);
            return m;
        }).toList();

        Map<String, Object> out = new LinkedHashMap<>();
        out.put("scanTask", task == null ? null : taskSummary(task));
        out.put("events", task == null ? List.of() : taskEvents(task.getId()));
        out.put("variants", items);
        return out;
    }

    /** 任务摘要（供批量汇总返回；summary 解析为对象）。 */
    private Map<String, Object> taskSummary(ModelAssetScanTask task) {
        Map<String, Object> t = new LinkedHashMap<>();
        t.put("id", String.valueOf(task.getId()));
        t.put("status", task.getStatus() == null ? null : task.getStatus().wire());
        t.put("progress", task.getProgress());
        t.put("retryCount", task.getRetryCount());
        t.put("errorMessage", task.getErrorMessage());
        t.put("summary", parseJson(task.getSummaryJson()));
        t.put("startedAt", task.getStartedAt());
        t.put("finishedAt", task.getFinishedAt());
        return t;
    }

    /** 打包导出报告/SBOM/溯源为 ZIP 字节。 */
    public byte[] exportBundle(long variantId) {
        ModelAssetVariant variant = variantRepository.findById(variantId)
                .orElseThrow(() -> new BizException(ErrorCode.NOT_FOUND, "变体不存在: " + variantId));
        java.io.ByteArrayOutputStream bos = new java.io.ByteArrayOutputStream();
        String prefix = variant.getStoragePrefix();
        java.util.Map<String, String> entries = new java.util.LinkedHashMap<>();
        if (prefix != null) {
            entries.put("report.json", scanSibling(variant, "report.json", "_report.json"));
            entries.put("sbom.cdx.json", scanSibling(variant, "sbom.cdx.json", "_sbom.cdx.json"));
            entries.put("provenance.json", scanSibling(variant, "provenance.json", "_provenance.json"));
        }
        try (java.util.zip.ZipOutputStream zip = new java.util.zip.ZipOutputStream(bos)) {
            for (java.util.Map.Entry<String, String> e : entries.entrySet()) {
                byte[] data = readBytes(e.getValue());
                if (data == null) {
                    continue;
                }
                zip.putNextEntry(new java.util.zip.ZipEntry(e.getKey()));
                zip.write(data);
                zip.closeEntry();
            }
            // 附加扫描详情摘要
            byte[] summary = objectMapper.writeValueAsBytes(detail(variantId));
            zip.putNextEntry(new java.util.zip.ZipEntry("scan-detail.json"));
            zip.write(summary);
            zip.closeEntry();
        } catch (Exception ex) {  // noqa: BLE001
            throw new BizException(ErrorCode.INVALID_PARAM, "导出失败: " + ex.getMessage());
        }
        return bos.toByteArray();
    }

    private byte[] readBytes(String uri) {
        if (uri == null) {
            return null;
        }
        try {
            String[] parsed = MinioTemplate.parseUri(uri);
            try (InputStream in = minioTemplate.getObject(parsed[0], parsed[1])) {
                return in.readAllBytes();
            }
        } catch (Exception ex) {  // noqa: BLE001
            return null;
        }
    }

    /** 变体体积（报告 files 求和，读取失败返回 0）。 */
    public long sizeBytes(ModelAssetVariant variant) {
        if (variant == null || variant.getReportUri() == null) {
            return 0L;
        }
        return sumSize(readReport(variant.getReportUri()));
    }

    /** 扫描任务事件。 */
    public List<Map<String, Object>> taskEvents(long taskId) {
        return jdbcTemplate.queryForList(
                "SELECT event, from_wire, to_wire, operator, detail, phase, variant, created_at "
                        + "FROM model_asset_variant_event WHERE task_id = ? ORDER BY created_at",
                taskId);
    }

    /** 变体事件（ack/rescan 等）。 */
    public List<Map<String, Object>> variantEvents(long variantId) {
        ModelAssetVariant variant = variantRepository.findById(variantId)
                .orElseThrow(() -> new BizException(ErrorCode.NOT_FOUND, "变体不存在: " + variantId));
        return jdbcTemplate.queryForList(
                "SELECT event, from_wire, to_wire, operator, detail, phase, variant, created_at "
                        + "FROM model_asset_variant_event WHERE variant = ? ORDER BY created_at",
                variant.getVariant());
    }

    /** 解析 JSON 字符串为 JsonNode（null/非法返回 null）。 */
    private JsonNode parseJsonNode(String text) {
        if (text == null || text.isBlank()) {
            return null;
        }
        try {
            return objectMapper.readTree(text);
        } catch (Exception ex) {  // noqa: BLE001
            return null;
        }
    }

    /** 读取某扫描任务的聚合报告（历史版本，过程痕迹）。 */
    public java.util.Map<String, Object> scanTaskReport(long taskId) {
        var task = scanTaskRepository.findById(taskId)
                .orElseThrow(() -> new com.maas.common.core.exception.BizException(
                        com.maas.common.core.error.ErrorCode.NOT_FOUND, "扫描任务不存在: " + taskId));
        String uri = task.getReportUri();
        if (uri == null || uri.isBlank()) {
            String p = task.getStoragePrefix();
            if (p == null || p.isBlank()) {
                return java.util.Map.of();
            }
            uri = (p.endsWith("/") ? p : p + "/") + "_scan_report.json";
        }
        JsonNode report = readReport(uri);
        if (report == null || report.isMissingNode() || report.isNull()) {
            return java.util.Map.of();
        }
        return objectMapper.convertValue(report, java.util.Map.class);
    }

    /** 扫描侧车新路径：reportUri 同目录；旧数据回退 storagePrefix 根。 */
    private static String scanSibling(ModelAssetVariant variant, String name, String legacyName) {
        String report = variant.getReportUri();
        if (report != null && report.contains("/_scan/")) {
            return report.substring(0, report.lastIndexOf('/') + 1) + name;
        }
        String prefix = variant.getStoragePrefix();
        return prefix == null ? legacyName : prefix + legacyName;
    }

    private JsonNode readReport(String uri) {
        if (uri == null || uri.isBlank()) {
            return null;
        }
        try {
            String[] parsed = MinioTemplate.parseUri(uri);
            try (InputStream in = minioTemplate.getObject(parsed[0], parsed[1])) {
                return objectMapper.readTree(in);
            }
        } catch (Exception ex) {  // noqa: BLE001
            return null;
        }
    }

    private Map<String, Integer> stageTimings(ModelAssetScanTask task, String variant) {
        Map<String, Integer> out = new LinkedHashMap<>();
        if (task == null) {
            return out;
        }
        for (Map<String, Object> row : stageService.listStages(task.getId(), variant)) {
            Object d = row.get("duration_ms");
            if (d instanceof Number n) {
                out.put(String.valueOf(row.get("phase")), n.intValue());
            }
        }
        return out;
    }

    private List<Map<String, Object>> buildStages(JsonNode report, Map<String, Integer> timings) {
        List<Map<String, Object>> stages = new ArrayList<>();
        // 1) 完整性校验（checks）
        JsonNode checks = report == null ? null : report.get("checks");
        boolean anyCheck = checks != null && checks.isArray() && checks.size() > 0;
        boolean structOk = anyCheck;
        boolean anyWarn = false;
        String checkTool = null;
        String checkDetail = null;
        String integrityReason = null;
        List<String> failDetails = new ArrayList<>();
        if (anyCheck) {
            for (JsonNode c : checks) {
                boolean ok = c.path("ok").asBoolean(true);
                String reason = c.hasNonNull("reasonCode") ? c.path("reasonCode").asText(null) : null;
                if (!ok) {
                    structOk = false;
                    if (integrityReason == null && reason != null) {
                        integrityReason = reason;
                    }
                    failDetails.add(c.path("detail").asText(""));
                } else if ("warn".equals(c.path("severity").asText(""))) {
                    anyWarn = true;
                    if (integrityReason == null) {
                        integrityReason = reason;
                    }
                }
                if (checkTool == null) {
                    checkTool = c.path("tool").asText(null);
                }
                if (checkDetail == null) {
                    checkDetail = c.path("detail").asText(null);
                }
                if ("onnx-structure".equals(c.path("tool").asText()) && integrityReason == null) {
                    integrityReason = "onnx_deep_unavailable";
                }
            }
        } else {
            integrityReason = "not_applicable";
        }
        String integrityStatus = !anyCheck ? "not_run"
                : (structOk ? (anyWarn ? "warn" : "ok") : "failed");
        String integrityDetail = failDetails.isEmpty() ? checkDetail : String.join(" | ", failDetails);
        stages.add(stage("integrity", integrityStatus, checkTool, null, timings.get("verifying"),
                integrityReason, integrityDetail));

        // 2) 恶意扫描（security）
        JsonNode security = report == null ? null : report.get("security");
        String secLevel = security == null ? "skipped" : security.path("level").asText("skipped");
        String secTool = null;
        if (security != null && security.path("scanners").isArray() && security.path("scanners").size() > 0) {
            secTool = security.path("scanners").get(0).path("tool").asText(null);
        }
        String malwareStatus = "safe".equals(secLevel) ? "ok"
                : ("risk".equals(secLevel) ? "failed" : ("warn".equals(secLevel) ? "warn" : "skipped"));
        String malwareReason = null;
        if ("skipped".equals(secLevel)) {
            malwareReason = "no_untrusted_files";
            if (security != null && security.path("scanners").isArray()) {
                for (JsonNode sc : security.path("scanners")) {
                    for (JsonNode f : sc.path("findings")) {
                        if ("scan_disabled".equals(f.path("message").asText())) {
                            malwareReason = "disabled";
                        }
                    }
                }
            }
        }
        stages.add(stage("malware", malwareStatus, secTool, null, timings.get("scanning"),
                malwareReason,
                "sandbox=" + (security == null ? "-" : security.path("sandbox").asText("-"))));

        // 3) 元数据
        JsonNode arch = report == null ? null : report.get("architecture");
        boolean metaOk = arch != null && arch.hasNonNull("arch");
        stages.add(stage("metadata", metaOk ? "ok" : "warn", "model-scanner", null,
                timings.get("metadata_extracting"), metaOk ? null : "config_missing",
                arch == null ? null : "arch=" + arch.path("arch").asText("-")));

        // 4) 合规（license）
        JsonNode license = report == null ? null : report.get("license");
        String licStatus = license == null ? "warn" : license.path("status").asText("warn");
        String licSource = license == null ? "none" : license.path("source").asText("none");
        String compliance = "pass".equals(licStatus) ? "ok" : ("block".equals(licStatus) ? "failed" : "warn");
        stages.add(stage("compliance", compliance, "rule-engine", null, timings.get("compliance_checking"),
                "none".equals(licSource) ? "no_license_declared" : null,
                license == null ? null : "matchType=" + license.path("matchType").asText("-")));
        return stages;
    }

    private Map<String, Object> stage(String key, String status, String tool, String toolVersion,
                                      Integer durationMs, String reasonCode, String detail) {
        Map<String, Object> m = new LinkedHashMap<>();
        m.put("key", key);
        m.put("status", status);
        m.put("tool", tool);
        m.put("toolVersion", toolVersion);
        m.put("durationMs", durationMs);
        m.put("reasonCode", reasonCode);
        m.put("detail", detail);
        return m;
    }

    private long sumSize(JsonNode report) {
        long total = 0;
        if (report != null && report.path("files").isArray()) {
            for (JsonNode f : report.path("files")) {
                total += f.path("size").asLong(0);
            }
        }
        return total;
    }

    private Object json(JsonNode node) {
        if (node == null || node.isMissingNode() || node.isNull()) {
            return null;
        }
        return objectMapper.convertValue(node, Object.class);
    }

    /** 解析 JSON 字符串为对象（失败返回 null）。 */
    private Object parseJson(String text) {
        if (text == null || text.isBlank()) {
            return null;
        }
        try {
            return objectMapper.readValue(text, Object.class);
        } catch (Exception ex) {  // noqa: BLE001
            return null;
        }
    }
}
