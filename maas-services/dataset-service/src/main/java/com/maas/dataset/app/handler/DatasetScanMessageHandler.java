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
import com.maas.dataset.app.service.DatasetScanStageService;
import com.maas.dataset.app.support.DatasetScanEventPublisher;
import com.maas.dataset.app.support.DatasetScanTransitionService;
import com.maas.dataset.domain.entity.Dataset;
import com.maas.dataset.domain.entity.DatasetScanTask;
import com.maas.dataset.domain.repository.DatasetRepository;
import com.maas.dataset.domain.repository.DatasetScanTaskRepository;
import com.maas.dataset.domain.vo.DatasetScanEvent;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.stereotype.Component;

import java.io.InputStream;
import java.time.OffsetDateTime;
import java.util.LinkedHashMap;
import java.util.Map;

/**
 * 数据集收尾扫描消息处理（dataset-scanner）：ACK/PROGRESS/RESULT/ERROR。
 *
 * <p>RESULT 时从报告 JSON 回填 dataset.scan_* 并完成任务。</p>
 */
@Component
public class DatasetScanMessageHandler {

    private static final Logger log = LoggerFactory.getLogger(DatasetScanMessageHandler.class);

    private final DatasetScanTaskRepository scanTaskRepository;
    private final DatasetRepository datasetRepository;
    private final DatasetScanTransitionService transitions;
    private final MinioTemplate minioTemplate;
    private final ObjectMapper objectMapper;
    private final DatasetScanStageService stageService;
    private final DatasetScanEventPublisher eventPublisher;
    private final com.maas.dataset.app.support.DatasetLicensePolicy licensePolicy;
    private final com.maas.dataset.app.service.DatasetRowCountBackfillService rowCountBackfillService;

    public DatasetScanMessageHandler(DatasetScanTaskRepository scanTaskRepository,
                                     DatasetRepository datasetRepository,
                                     DatasetScanTransitionService transitions,
                                     MinioTemplate minioTemplate,
                                     ObjectMapper objectMapper,
                                     DatasetScanStageService stageService,
                                     DatasetScanEventPublisher eventPublisher,
                                     com.maas.dataset.app.support.DatasetLicensePolicy licensePolicy,
                                     com.maas.dataset.app.service.DatasetRowCountBackfillService rowCountBackfillService) {
        this.scanTaskRepository = scanTaskRepository;
        this.datasetRepository = datasetRepository;
        this.transitions = transitions;
        this.minioTemplate = minioTemplate;
        this.objectMapper = objectMapper;
        this.stageService = stageService;
        this.eventPublisher = eventPublisher;
        this.licensePolicy = licensePolicy;
        this.rowCountBackfillService = rowCountBackfillService;
    }

    /** TASK_ACK。 */
    public void onAck(String taskId, WsPayloads.TaskAck payload) {
        long id = parseId(taskId);
        if (scanTaskRepository.findById(id).isEmpty()) {
            return;
        }
        if (payload.accepted()) {
            Map<String, Object> sets = new LinkedHashMap<>();
            sets.put("started_at", OffsetDateTime.now());
            sets.put("error_message", null);
            transitions.transition(id, DatasetScanEvent.ACCEPT, sets, "system", null);
        } else {
            transitions.transition(id, DatasetScanEvent.FAIL,
                    Map.of("error_message", "scanner rejected: " + payload.reason(),
                            "finished_at", OffsetDateTime.now()), "system", null);
        }
    }

    /** TASK_PROGRESS。 */
    public void onProgress(String taskId, WsPayloads.TaskProgress payload) {
        long id = parseId(taskId);
        DatasetScanTask task = scanTaskRepository.findById(id).orElse(null);
        if (task == null) {
            return;
        }
        String group = payload.metrics() == null ? null : payload.metrics().path("group").asText(null);
        stageService.recordPhase(id, group, payload.phase());
        String detail = "progress=" + payload.progress() + "%";
        transitions.transition(id, DatasetScanEvent.PROGRESS, Map.of("progress", payload.progress()),
                "system", detail, group, payload.phase());
        eventPublisher.publish(task, group, payload.phase());
    }

    /** TASK_RESULT：回填 dataset 并完成；无报告则失败。 */
    public void onResult(String taskId, WsPayloads.TaskResult payload) {
        long id = parseId(taskId);
        DatasetScanTask task = scanTaskRepository.findById(id).orElse(null);
        if (task == null) {
            return;
        }
        boolean filled = fillFromReport(task, payload.outputUri());
        stageService.closeTask(id);
        if (!filled) {
            transitions.transition(id, DatasetScanEvent.FAIL,
                    Map.of("error_message", "scanner 未返回可用报告 (status=" + payload.status() + ")",
                            "finished_at", OffsetDateTime.now()), "system", null);
            scanTaskRepository.findById(id).ifPresent(t -> eventPublisher.publish(t, null, null));
            return;
        }
        Map<String, Object> sets = new LinkedHashMap<>();
        sets.put("progress", 100);
        sets.put("finished_at", OffsetDateTime.now());
        sets.put("summary_json", summaryJson(payload.outputUri()));
        sets.put("error_message", null);
        transitions.transition(id, DatasetScanEvent.COMPLETE, sets, "system", payload.outputUri());
        scanTaskRepository.findById(id).ifPresent(t -> eventPublisher.publish(t, null, null));
        log.info("[HUB DATASET SCAN RESULT] taskId={} report={}", taskId, payload.outputUri());
    }

    /** TASK_ERROR。 */
    public void onError(String taskId, WsPayloads.TaskError payload) {
        long id = parseId(taskId);
        if (scanTaskRepository.findById(id).isEmpty()) {
            return;
        }
        stageService.closeTask(id);
        transitions.transition(id, DatasetScanEvent.FAIL,
                Map.of("error_message", payload.code() + ": " + payload.message(),
                        "finished_at", OffsetDateTime.now()), "system", null);
        scanTaskRepository.findById(id).ifPresent(t -> eventPublisher.publish(t, null, null));
    }

    /** 读取报告并回填 dataset.scan_*；成功返回 true。 */
    private boolean fillFromReport(DatasetScanTask task, String reportUri) {
        if (reportUri == null || reportUri.isBlank()) {
            return false;
        }
        try {
            String[] parsed = MinioTemplate.parseUri(reportUri);
            try (InputStream in = minioTemplate.getObject(parsed[0], parsed[1])) {
                JsonNode report = objectMapper.readTree(in);
                Dataset dataset = datasetRepository.findById(task.getDatasetId()).orElse(null);
                if (dataset == null) {
                    return false;
                }
                String status = report.path("status").asText("warn");
                String disposition = report.path("disposition").asText("warn");
                // 许可策略覆盖：block 阻止调度；unknown/自定义降级为 warn
                String matchType = report.path("license").path("matchType").asText(null);
                String decision = licensePolicy.evaluate(matchType);
                if ("block".equals(decision)) {
                    status = "blocked";
                    disposition = "block";
                } else if ("warn".equals(decision) && "ready".equals(status)) {
                    status = "warn";
                    disposition = "warn";
                }
                dataset.markScanned(status, disposition,
                        json(report.get("license")), json(report.get("stats")),
                        json(report.get("structure")), reportUri);
                // 扫描报告回填统计，修复导入后 rowCount=0 / sizeBytes=null。
                JsonNode stats = report.path("stats");
                if ((dataset.getRowCount() == null || dataset.getRowCount() == 0)
                        && stats.hasNonNull("totalRows")) {
                    dataset.setRowCount(stats.path("totalRows").asLong());
                }
                if ((dataset.getSizeBytes() == null || dataset.getSizeBytes() <= 0)
                        && stats.hasNonNull("totalBytes")) {
                    dataset.setSizeBytes(stats.path("totalBytes").asLong());
                }
                datasetRepository.update(dataset);
                if (dataset.getRowCount() == null || dataset.getRowCount() == 0) {
                    rowCountBackfillService.backfillOne(dataset.getId());
                }
                return true;
            }
        } catch (Exception ex) {  // noqa: BLE001
            log.warn("[HUB DATASET SCAN RESULT] read report failed uri={}: {}", reportUri, ex.getMessage());
            return false;
        }
    }

    /** 报告 stats 作为任务 summary_json。 */
    private String summaryJson(String reportUri) {
        try {
            String[] parsed = MinioTemplate.parseUri(reportUri);
            try (InputStream in = minioTemplate.getObject(parsed[0], parsed[1])) {
                JsonNode report = objectMapper.readTree(in);
                return json(report.get("stats"));
            }
        } catch (Exception ex) {  // noqa: BLE001
            return null;
        }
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
