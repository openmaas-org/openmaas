/*
 * AI-MaaS - AI Model as a Service Platform
 * Copyright (c) 2026 清如许 <solomonxu@163.com>
 * SPDX-License-Identifier: Apache-2.0
 */

package com.maas.dataset.adapter.web;

import com.maas.common.core.error.ErrorCode;
import com.maas.common.core.exception.BizException;
import com.maas.common.core.result.Result;
import com.maas.dataset.app.service.DatasetScanService;
import com.maas.dataset.domain.entity.Dataset;
import com.maas.dataset.domain.entity.DatasetScanTask;
import com.maas.dataset.domain.repository.DatasetRepository;
import com.maas.dataset.domain.repository.DatasetScanTaskRepository;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.tags.Tag;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

import java.time.OffsetDateTime;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/** 数据集收尾扫描接口。 */
@Tag(name = "数据集收尾扫描", description = "触发/查询/取消数据集收尾分析")
@RestController
@RequestMapping("/api/v1")
public class DatasetScanController {

    private final DatasetScanService scanService;
    private final DatasetScanTaskRepository scanTaskRepository;
    private final DatasetRepository datasetRepository;
    private final JdbcTemplate jdbcTemplate;
    private final com.maas.dataset.app.support.DatasetLicensePolicy licensePolicy;
    private final com.maas.common.minio.MinioTemplate minioTemplate;
    private final com.fasterxml.jackson.databind.ObjectMapper objectMapper;

    public DatasetScanController(DatasetScanService scanService,
                                 DatasetScanTaskRepository scanTaskRepository,
                                 DatasetRepository datasetRepository,
                                 JdbcTemplate jdbcTemplate,
                                 com.maas.dataset.app.support.DatasetLicensePolicy licensePolicy,
                                 com.maas.common.minio.MinioTemplate minioTemplate,
                                 com.fasterxml.jackson.databind.ObjectMapper objectMapper) {
        this.scanService = scanService;
        this.scanTaskRepository = scanTaskRepository;
        this.datasetRepository = datasetRepository;
        this.jdbcTemplate = jdbcTemplate;
        this.licensePolicy = licensePolicy;
        this.minioTemplate = minioTemplate;
        this.objectMapper = objectMapper;
    }

    /** 读取扫描报告（供面板展示 dedup/validation/media）。 */
    private Object readReport(String uri) {
        if (uri == null || uri.isBlank()) {
            return null;
        }
        try {
            String[] parsed = com.maas.common.minio.MinioTemplate.parseUri(uri);
            try (java.io.InputStream in = minioTemplate.getObject(parsed[0], parsed[1])) {
                return objectMapper.readTree(in);
            }
        } catch (Exception ex) {  // noqa: BLE001
            return null;
        }
    }

    /** 调度判定（供训练/评测引用前校验；blocked 拒绝调度）。 */
    @Operation(summary = "数据集扫描调度判定")
    @GetMapping("/internal/datasets/{id}/scan-decision")
    public Result<Map<String, Object>> scanDecision(@PathVariable Long id) {
        Dataset d = requireDataset(id);
        boolean schedulable = d.getScanStatus() != null
                && licensePolicy.schedulable(d.getScanStatus(), d.getScanDisposition());
        Map<String, Object> m = new LinkedHashMap<>();
        m.put("datasetId", String.valueOf(id));
        m.put("scanStatus", d.getScanStatus());
        m.put("scanDisposition", d.getScanDisposition());
        m.put("schedulable", schedulable);
        m.put("scanned", d.getScannedAt() != null);
        return Result.ok(m);
    }

    /** 触发收尾扫描（无活动任务则创建）。 */
    @Operation(summary = "触发数据集收尾扫描")
    @PostMapping("/datasets/{id}/asset-scan")
    public Result<Map<String, Object>> trigger(@PathVariable Long id) {
        Dataset dataset = requireDataset(id);
        DatasetScanTask task = scanService.trigger(id, dataset.getVersion(), dataset.getStorageUri());
        return Result.ok(toTask(task));
    }

    /** 最近一次扫描任务。 */
    @Operation(summary = "最近收尾扫描任务")
    @GetMapping("/datasets/{id}/asset-scan-task")
    public Result<Map<String, Object>> latest(@PathVariable Long id) {
        return Result.ok(scanTaskRepository.findLatestByDataset(id).map(this::toTask).orElse(null));
    }

    /** 任务详情。 */
    @Operation(summary = "扫描任务详情")
    @GetMapping("/dataset-asset-scan-tasks/{id}")
    public Result<Map<String, Object>> task(@PathVariable Long id) {
        DatasetScanTask t = scanTaskRepository.findById(id)
                .orElseThrow(() -> new BizException(ErrorCode.SCAN_TASK_NOT_FOUND, "扫描任务不存在: " + id));
        return Result.ok(toTask(t));
    }

    /** 取消扫描任务。 */
    @Operation(summary = "取消扫描任务")
    @PostMapping("/dataset-asset-scan-tasks/{id}/cancel")
    public Result<Map<String, Object>> cancel(@PathVariable Long id) {
        DatasetScanTask t = scanTaskRepository.findById(id)
                .orElseThrow(() -> new BizException(ErrorCode.SCAN_TASK_NOT_FOUND, "扫描任务不存在: " + id));
        return Result.ok(toTask(scanService.cancel(id, "cancelled by user")));
    }

    /** 任务事件。 */
    @Operation(summary = "扫描任务事件")
    @GetMapping("/dataset-asset-scan-tasks/{id}/events")
    public Result<List<Map<String, Object>>> events(@PathVariable Long id) {
        return Result.ok(jdbcTemplate.queryForList(
                "SELECT event, from_wire, to_wire, operator, detail, phase, group_key, created_at "
                        + "FROM dataset_scan_event WHERE task_id = ? ORDER BY created_at", id));
    }

    /** 收尾扫描面板汇总（任务 + 事件 + 数据集扫描字段）。 */
    @Operation(summary = "数据集收尾扫描汇总")
    @GetMapping("/datasets/{id}/asset-scan-summary")
    public Result<Map<String, Object>> summary(@PathVariable Long id) {
        Dataset dataset = requireDataset(id);
        Map<String, Object> out = new LinkedHashMap<>();
        out.put("scanTask", scanTaskRepository.findLatestByDataset(id).map(this::toTask).orElse(null));
        out.put("scan", toScan(dataset));
        out.put("report", readReport(dataset.getScanReportUri()));
        out.put("events", jdbcTemplate.queryForList(
                "SELECT event, from_wire, to_wire, operator, detail, phase, group_key, created_at "
                        + "FROM dataset_scan_event WHERE task_id = "
                        + "(SELECT id FROM dataset_scan_task WHERE dataset_id = ? AND deleted = 0 "
                        + "ORDER BY created_at DESC LIMIT 1) ORDER BY created_at", id));
        out.put("stages", jdbcTemplate.queryForList(
                "SELECT group_key, phase, started_at, finished_at, duration_ms, detail "
                        + "FROM dataset_scan_stage WHERE task_id = "
                        + "(SELECT id FROM dataset_scan_task WHERE dataset_id = ? AND deleted = 0 "
                        + "ORDER BY created_at DESC LIMIT 1) ORDER BY started_at", id));
        return Result.ok(out);
    }

    /** 人工确认（warn 变体放行）。 */
    @Operation(summary = "数据集扫描人工确认")
    @PostMapping("/datasets/{id}/asset-scan/ack")
    public Result<Map<String, Object>> ack(@PathVariable Long id,
                                           @RequestBody(required = false) Map<String, Object> body) {
        Dataset dataset = requireDataset(id);
        String note = body == null ? null : String.valueOf(body.getOrDefault("note", ""));
        dataset.setScanAckedAt(OffsetDateTime.now());
        dataset.setScanAckNote(note);
        if (dataset.getScanStatus() != null && "warn".equals(dataset.getScanStatus())) {
            dataset.setScanStatus("ready");
            dataset.setScanDisposition("allow");
        }
        datasetRepository.update(dataset);
        return Result.ok(toScan(dataset));
    }

    private Dataset requireDataset(Long id) {
        return datasetRepository.findById(id)
                .orElseThrow(() -> new BizException(ErrorCode.DATASET_NOT_FOUND, "数据集不存在"));
    }

    private Map<String, Object> toTask(DatasetScanTask t) {
        Map<String, Object> m = new LinkedHashMap<>();
        m.put("id", String.valueOf(t.getId()));
        m.put("datasetId", t.getDatasetId() == null ? null : String.valueOf(t.getDatasetId()));
        m.put("datasetVersion", t.getDatasetVersion());
        m.put("storagePrefix", t.getStoragePrefix());
        m.put("status", t.getStatus() == null ? null : t.getStatus().wire());
        m.put("progress", t.getProgress());
        m.put("retryCount", t.getRetryCount());
        m.put("errorMessage", t.getErrorMessage());
        m.put("summary", t.getSummaryJson());
        m.put("startedAt", t.getStartedAt());
        m.put("finishedAt", t.getFinishedAt());
        return m;
    }

    /** 扫描报告相对数据前缀的路径，供文件服务读取。 */
    private String relativeReportPath(Dataset dataset) {
        String prefix = dataset.getStorageUri();
        String report = dataset.getScanReportUri();
        if (prefix == null || report == null) {
            return null;
        }
        String base = prefix.endsWith("/") ? prefix : prefix.substring(0, prefix.lastIndexOf('/') + 1);
        return report.startsWith(base) ? report.substring(base.length()) : null;
    }

    private Map<String, Object> toScan(Dataset dataset) {
        Map<String, Object> m = new LinkedHashMap<>();
        m.put("status", dataset.getScanStatus());
        m.put("disposition", dataset.getScanDisposition());
        m.put("license", dataset.getLicenseJson());
        m.put("stats", dataset.getStatsJson());
        m.put("split", dataset.getSplitJson());
        m.put("reportUri", dataset.getScanReportUri());
        m.put("reportPath", relativeReportPath(dataset));
        m.put("scannedAt", dataset.getScannedAt());
        m.put("ackedAt", dataset.getScanAckedAt());
        m.put("ackNote", dataset.getScanAckNote());
        m.put("provenance", dataset.getProvenanceJson());
        return m;
    }
}
