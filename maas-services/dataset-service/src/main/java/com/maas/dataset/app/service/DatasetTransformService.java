/*
 * AI-MaaS - AI Model as a Service Platform
 * Copyright (c) 2026 清如许 <solomonxu@163.com>
 * SPDX-License-Identifier: Apache-2.0
 */

package com.maas.dataset.app.service;

import com.maas.common.core.error.ErrorCode;
import com.maas.common.core.exception.BizException;
import com.maas.common.core.tenant.TenantContext;
import com.maas.dataset.domain.entity.DatasetTransformTask;
import com.maas.dataset.domain.port.DatasetTransformCommandPort;
import com.maas.dataset.domain.repository.DatasetTransformTaskRepository;
import com.maas.dataset.domain.statemachine.DatasetTransformStateMachine;
import com.maas.dataset.domain.vo.DatasetTransformAssignment;
import com.maas.dataset.domain.vo.DatasetTransformEvent;
import com.maas.dataset.domain.vo.DatasetTransformStatus;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.time.OffsetDateTime;
import java.util.LinkedHashMap;
import java.util.Map;
import java.util.Optional;

/** 数据集派生处理编排：创建/下发/重派/取消。 */
@Service
public class DatasetTransformService {

    private static final Logger log = LoggerFactory.getLogger(DatasetTransformService.class);

    private final DatasetTransformTaskRepository repository;
    private final DatasetTransformCommandPort commandPort;
    private final com.maas.dataset.domain.repository.DatasetRepository datasetRepository;
    private final boolean enabled;

    public DatasetTransformService(DatasetTransformTaskRepository repository,
                                   DatasetTransformCommandPort commandPort,
                                   com.maas.dataset.domain.repository.DatasetRepository datasetRepository,
                                   @Value("${maas.dataset.transform.enabled:true}") boolean enabled) {
        this.repository = repository;
        this.commandPort = commandPort;
        this.datasetRepository = datasetRepository;
        this.enabled = enabled;
    }

    /** 触发派生处理：存在活动任务则复用。 */
    @Transactional
    public DatasetTransformTask trigger(Long datasetId, Integer sourceVersion, String storagePrefix,
                                        String outputPrefix, String opsJson) {
        if (!enabled) {
            throw new BizException(ErrorCode.INVALID_PARAM, "数据集派生处理未启用");
        }
        int ver = sourceVersion == null ? 1 : sourceVersion;
        Optional<DatasetTransformTask> active = repository.findActive(datasetId, ver);
        if (active.isPresent()) {
            return active.get();
        }
        DatasetTransformTask task = new DatasetTransformTask();
        task.setDatasetId(datasetId);
        task.setSourceVersion(ver);
        task.setOutputPrefix(outputPrefix);
        task.setOpsJson(opsJson);
        task.setStatus(DatasetTransformStatus.PENDING);
        task.setProgress(0);
        task.setRetryCount(0);
        DatasetTransformTask saved = repository.save(task);
        log.info("[DATASET TRANSFORM] created taskId={} datasetId={} ver={} out={}",
                saved.getId(), datasetId, ver, outputPrefix);
        dispatchIfOnline(saved, storagePrefix);
        return saved;
    }

    private void dispatchIfOnline(DatasetTransformTask task, String storagePrefix) {
        if (!commandPort.isTransformerOnline(TenantContext.getTenantId())) {
            log.debug("[DATASET TRANSFORM] no transformer online, task {} stays pending", task.getId());
            return;
        }
        commandPort.assignTransformTask(new DatasetTransformAssignment(
                task.getId().toString(), task.getDatasetId(), task.getSourceVersion(),
                storagePrefix, task.getOutputPrefix(), task.getOpsJson(), 86400));
    }

    /** 节点上线后重派 pending。 */
    @Transactional
    public void redispatchPending(long tenantId) {
        for (DatasetTransformTask task : repository.findByStatus(DatasetTransformStatus.PENDING)) {
            String sourcePrefix = datasetRepository.findById(task.getDatasetId())
                    .map(d -> d.getStorageUri()).orElse(null);
            if (sourcePrefix != null) {
                dispatchIfOnline(task, sourcePrefix);
            }
        }
    }

    /** 取消任务。 */
    @Transactional
    public DatasetTransformTask cancel(Long taskId, String reason) {
        DatasetTransformTask task = repository.findById(taskId)
                .orElseThrow(() -> new BizException(ErrorCode.NOT_FOUND, "派生任务不存在: " + taskId));
        transition(task, DatasetTransformEvent.CANCEL,
                Map.of("finished_at", OffsetDateTime.now()), reason);
        commandPort.cancelTask(taskId.toString(), reason == null ? "cancelled" : reason);
        return repository.findById(taskId).orElse(task);
    }

    /** 简单状态转换（加载→状态机→更新）。 */
    @Transactional
    public void transition(DatasetTransformTask task, DatasetTransformEvent event,
                           Map<String, Object> extra, String detail) {
        if (task.isTerminal()) {
            return;
        }
        DatasetTransformStatus to = DatasetTransformStateMachine.INSTANCE.transition(task.getStatus(), event);
        task.setStatus(to);
        if (extra != null) {
            if (extra.containsKey("error_message")) {
                task.setErrorMessage((String) extra.get("error_message"));
            }
            if (extra.containsKey("progress")) {
                task.setProgress((Integer) extra.get("progress"));
            }
            if (extra.containsKey("started_at")) {
                task.setStartedAt((OffsetDateTime) extra.get("started_at"));
            }
            if (extra.containsKey("finished_at")) {
                task.setFinishedAt((OffsetDateTime) extra.get("finished_at"));
            }
        }
        repository.update(task);
    }

    /** 供 handler 直接更新报告/产出。 */
    @Transactional
    public void completeWithReport(DatasetTransformTask task, String reportJson, Long derivedDatasetId) {
        Map<String, Object> sets = new LinkedHashMap<>();
        DatasetTransformStatus to = DatasetTransformStateMachine.INSTANCE.transition(
                task.getStatus(), DatasetTransformEvent.COMPLETE);
        task.setStatus(to);
        task.setProgress(100);
        task.setFinishedAt(OffsetDateTime.now());
        task.setErrorMessage(null);
        task.setReportJson(reportJson);
        task.setDerivedDatasetId(derivedDatasetId);
        repository.update(task);
    }
}
