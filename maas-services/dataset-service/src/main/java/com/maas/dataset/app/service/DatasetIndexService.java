/*
 * AI-MaaS - AI Model as a Service Platform
 * Copyright (c) 2026 清如许 <solomonxu@163.com>
 * SPDX-License-Identifier: Apache-2.0
 */

package com.maas.dataset.app.service;

import com.maas.common.core.tenant.TenantContext;
import com.maas.dataset.domain.entity.DatasetIndexTask;
import com.maas.dataset.domain.port.DatasetIndexCommandPort;
import com.maas.dataset.domain.repository.DatasetIndexTaskRepository;
import com.maas.dataset.domain.repository.DatasetRepository;
import com.maas.dataset.domain.statemachine.DatasetIndexStateMachine;
import com.maas.dataset.domain.vo.DatasetIndexAssignment;
import com.maas.dataset.domain.vo.DatasetIndexEvent;
import com.maas.dataset.domain.vo.DatasetIndexStatus;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.time.OffsetDateTime;
import java.util.Map;
import java.util.Optional;

/** 数据集检索索引编排：创建/下发/重派/取消。 */
@Service
public class DatasetIndexService {

    private static final Logger log = LoggerFactory.getLogger(DatasetIndexService.class);

    private final DatasetIndexTaskRepository repository;
    private final DatasetRepository datasetRepository;
    private final DatasetIndexCommandPort commandPort;
    private final boolean enabled;

    public DatasetIndexService(DatasetIndexTaskRepository repository,
                              DatasetRepository datasetRepository,
                              DatasetIndexCommandPort commandPort,
                              @Value("${maas.dataset.index.enabled:true}") boolean enabled) {
        this.repository = repository; this.datasetRepository = datasetRepository;
        this.commandPort = commandPort; this.enabled = enabled;
    }

    /** 触发索引构建（存在活动任务则复用）。 */
    @Transactional
    public DatasetIndexTask trigger(Long datasetId, Integer sourceVersion,
                                    String storagePrefix, String outputPrefix) {
        if (!enabled) {
            throw new com.maas.common.core.exception.BizException(
                    com.maas.common.core.error.ErrorCode.INVALID_PARAM, "数据集检索索引未启用");
        }
        int ver = sourceVersion == null ? 1 : sourceVersion;
        Optional<DatasetIndexTask> active = repository.findActive(datasetId, ver);
        if (active.isPresent()) { return active.get(); }
        DatasetIndexTask task = new DatasetIndexTask();
        task.setDatasetId(datasetId);
        task.setSourceVersion(ver);
        task.setOutputPrefix(outputPrefix);
        task.setKind("bm25");
        task.setStatus(DatasetIndexStatus.PENDING);
        task.setProgress(0);
        task.setRetryCount(0);
        DatasetIndexTask saved = repository.save(task);
        log.info("[DATASET INDEX] created taskId={} datasetId={} out={}", saved.getId(), datasetId, outputPrefix);
        dispatchIfOnline(saved, storagePrefix);
        return saved;
    }

    private void dispatchIfOnline(DatasetIndexTask task, String storagePrefix) {
        if (!commandPort.isIndexerOnline(TenantContext.getTenantId())) {
            log.debug("[DATASET INDEX] no indexer online, task {} stays pending", task.getId());
            return;
        }
        commandPort.assignIndexTask(new DatasetIndexAssignment(task.getId().toString(),
                task.getDatasetId(), task.getSourceVersion(), storagePrefix,
                task.getOutputPrefix(), 86400));
    }

    /** 节点上线后重派 pending。 */
    @Transactional
    public void redispatchPending(long tenantId) {
        for (DatasetIndexTask task : repository.findByStatus(DatasetIndexStatus.PENDING)) {
            String src = datasetRepository.findById(task.getDatasetId())
                    .map(d -> d.getStorageUri()).orElse(null);
            if (src != null) { dispatchIfOnline(task, src); }
        }
    }

    /** 取消任务。 */
    @Transactional
    public DatasetIndexTask cancel(Long taskId, String reason) {
        DatasetIndexTask task = repository.findById(taskId).orElseThrow(() ->
                new com.maas.common.core.exception.BizException(
                        com.maas.common.core.error.ErrorCode.NOT_FOUND, "索引任务不存在: " + taskId));
        transition(task, DatasetIndexEvent.CANCEL, Map.of("finished_at", OffsetDateTime.now()), reason);
        commandPort.cancelTask(taskId.toString(), reason == null ? "cancelled" : reason);
        return repository.findById(taskId).orElse(task);
    }

    /** 简单状态转换。 */
    @Transactional
    public void transition(DatasetIndexTask task, DatasetIndexEvent event,
                           Map<String, Object> extra, String detail) {
        if (task.isTerminal()) { return; }
        DatasetIndexStatus to = DatasetIndexStateMachine.INSTANCE.transition(task.getStatus(), event);
        task.setStatus(to);
        if (extra != null) {
            if (extra.containsKey("error_message")) { task.setErrorMessage((String) extra.get("error_message")); }
            if (extra.containsKey("progress")) { task.setProgress((Integer) extra.get("progress")); }
            if (extra.containsKey("started_at")) { task.setStartedAt((OffsetDateTime) extra.get("started_at")); }
            if (extra.containsKey("finished_at")) { task.setFinishedAt((OffsetDateTime) extra.get("finished_at")); }
        }
        repository.update(task);
    }

    /** 完成并记录索引地址/报告。 */
    @Transactional
    public void completeWithReport(DatasetIndexTask task, String reportJson, String indexUri) {
        task.setStatus(DatasetIndexStateMachine.INSTANCE.transition(
                task.getStatus(), DatasetIndexEvent.COMPLETE));
        task.setProgress(100);
        task.setFinishedAt(OffsetDateTime.now());
        task.setErrorMessage(null);
        task.setReportJson(reportJson);
        task.setIndexUri(indexUri);
        repository.update(task);
    }
}
