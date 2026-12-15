/*
 * AI-MaaS - AI Model as a Service Platform
 * Copyright (c) 2026 清如许 <solomonxu@163.com>
 * SPDX-License-Identifier: Apache-2.0
 */

package com.maas.dataset.app.handler;

import com.maas.common.minio.MinioTemplate;
import com.maas.common.runtime.ws.WsPayloads;
import com.maas.dataset.app.service.DatasetIndexService;
import com.maas.dataset.domain.entity.Dataset;
import com.maas.dataset.domain.entity.DatasetIndexTask;
import com.maas.dataset.domain.repository.DatasetIndexTaskRepository;
import com.maas.dataset.domain.repository.DatasetRepository;
import com.maas.dataset.domain.vo.DatasetIndexEvent;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.stereotype.Component;

import java.io.InputStream;
import java.nio.charset.StandardCharsets;
import java.time.OffsetDateTime;
import java.util.Map;

/** 数据集检索索引消息处理：ACK/PROGRESS/RESULT/ERROR；RESULT 回填 dataset.index_*。 */
@Component
public class DatasetIndexMessageHandler {

    private static final Logger log = LoggerFactory.getLogger(DatasetIndexMessageHandler.class);

    private final DatasetIndexTaskRepository taskRepository;
    private final DatasetRepository datasetRepository;
    private final DatasetIndexService service;
    private final MinioTemplate minioTemplate;

    public DatasetIndexMessageHandler(DatasetIndexTaskRepository taskRepository,
                                      DatasetRepository datasetRepository,
                                      DatasetIndexService service,
                                      MinioTemplate minioTemplate) {
        this.taskRepository = taskRepository; this.datasetRepository = datasetRepository;
        this.service = service; this.minioTemplate = minioTemplate;
    }

    /** TASK_ACK。 */
    public void onAck(String taskId, WsPayloads.TaskAck payload) {
        DatasetIndexTask task = taskRepository.findById(parseId(taskId)).orElse(null);
        if (task == null) { return; }
        if (payload.accepted()) {
            service.transition(task, DatasetIndexEvent.ACCEPT, Map.of("started_at", OffsetDateTime.now()), null);
        } else {
            service.transition(task, DatasetIndexEvent.FAIL,
                    Map.of("error_message", "indexer rejected: " + payload.reason(),
                            "finished_at", OffsetDateTime.now()), null);
        }
    }

    /** TASK_PROGRESS。 */
    public void onProgress(String taskId, WsPayloads.TaskProgress payload) {
        DatasetIndexTask task = taskRepository.findById(parseId(taskId)).orElse(null);
        if (task == null) { return; }
        service.transition(task, DatasetIndexEvent.PROGRESS, Map.of("progress", payload.progress()), null);
    }

    /** TASK_RESULT。 */
    public void onResult(String taskId, WsPayloads.TaskResult payload) {
        DatasetIndexTask task = taskRepository.findById(parseId(taskId)).orElse(null);
        if (task == null) { return; }
        if (!"succeeded".equals(payload.status())) {
            service.transition(task, DatasetIndexEvent.FAIL,
                    Map.of("error_message", "indexer status=" + payload.status(),
                            "finished_at", OffsetDateTime.now()), null);
            return;
        }
        String base = payload.outputUri() == null
                ? task.getOutputPrefix() + task.getId() + "/" : payload.outputUri();
        if (!base.endsWith("/")) {
            base = base + "/";
        }
        String indexUri = base + "index.json";
        String report = read(indexUri);
        if (report == null) {
            // 旧数据兼容
            indexUri = base + "_index.json";
            report = read(base + "_index_report.json");
        }
        final String storedIndexUri = indexUri;
        datasetRepository.findById(task.getDatasetId()).ifPresent(d -> {
            d.setIndexStatus("succeeded");
            d.setIndexUri(storedIndexUri);
            d.setIndexedAt(OffsetDateTime.now());
            datasetRepository.update(d);
        });
        service.completeWithReport(task, report, indexUri);
        log.info("[HUB DATASET INDEX RESULT] taskId={} indexUri={}", taskId, indexUri);
    }

    /** TASK_ERROR。 */
    public void onError(String taskId, WsPayloads.TaskError payload) {
        DatasetIndexTask task = taskRepository.findById(parseId(taskId)).orElse(null);
        if (task == null) { return; }
        service.transition(task, DatasetIndexEvent.FAIL,
                Map.of("error_message", payload.code() + ": " + payload.message(),
                        "finished_at", OffsetDateTime.now()), null);
    }

    private String read(String uri) {
        try {
            String[] parsed = MinioTemplate.parseUri(uri);
            try (InputStream in = minioTemplate.getObject(parsed[0], parsed[1])) {
                return new String(in.readAllBytes(), StandardCharsets.UTF_8);
            }
        } catch (Exception ex) {  // noqa: BLE001
            return null;
        }
    }

    private static long parseId(String taskId) { return Long.parseLong(taskId); }
}
