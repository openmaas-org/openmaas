/*
 * AI-MaaS - AI Model as a Service Platform
 * Copyright (c) 2026 清如许 <solomonxu@163.com>
 * SPDX-License-Identifier: Apache-2.0
 */

package com.maas.dataset.app.service;

import com.maas.common.core.tenant.TenantContext;
import com.maas.dataset.app.support.DatasetScanEventPort;
import com.maas.dataset.app.support.DatasetScanTransitionService;
import com.maas.dataset.domain.entity.DatasetScanTask;
import com.maas.dataset.domain.port.DatasetScanCommandPort;
import com.maas.dataset.domain.repository.DatasetScanTaskRepository;
import com.maas.dataset.domain.vo.DatasetScanAssignment;
import com.maas.dataset.domain.vo.DatasetScanEvent;
import com.maas.dataset.domain.vo.DatasetScanStatus;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.util.Optional;

/**
 * 数据集收尾扫描编排。
 *
 * <p>导入/上传成功后异步创建扫描任务；实际分析由 dataset-scanner 运行时执行。
 * 受开关 {@code maas.dataset.asset.scan.enabled} 控制。</p>
 */
@Service
public class DatasetScanService {

    private static final Logger log = LoggerFactory.getLogger(DatasetScanService.class);

    private final DatasetScanTaskRepository repository;
    private final DatasetScanEventPort eventPort;
    private final DatasetScanTransitionService transitions;
    private final DatasetScanCommandPort commandPort;
    private final boolean enabled;

    public DatasetScanService(DatasetScanTaskRepository repository,
                              DatasetScanEventPort eventPort,
                              DatasetScanTransitionService transitions,
                              DatasetScanCommandPort commandPort,
                              @Value("${maas.dataset.asset.scan.enabled:true}") boolean enabled) {
        this.repository = repository;
        this.eventPort = eventPort;
        this.transitions = transitions;
        this.commandPort = commandPort;
        this.enabled = enabled;
    }

    /** 导入成功后触发（受开关控制；幂等）。 */
    @Transactional
    public void onImportSucceeded(Long datasetId, Integer version, String storagePrefix) {
        if (!enabled) {
            log.debug("[DATASET SCAN] disabled, skip datasetId={}", datasetId);
            return;
        }
        trigger(datasetId, version, storagePrefix);
    }

    /** 触发扫描（人工重扫不受开关限制；存在活动任务则复用）。 */
    @Transactional
    public DatasetScanTask trigger(Long datasetId, Integer version, String storagePrefix) {
        int ver = version == null ? 1 : version;
        Optional<DatasetScanTask> active = repository.findActive(datasetId, ver);
        if (active.isPresent()) {
            log.debug("[DATASET SCAN] active task exists, reuse datasetId={} ver={}", datasetId, ver);
            return active.get();
        }
        DatasetScanTask task = new DatasetScanTask();
        task.setDatasetId(datasetId);
        task.setDatasetVersion(ver);
        task.setStoragePrefix(storagePrefix);
        task.setStatus(DatasetScanStatus.PENDING);
        task.setProgress(0);
        task.setRetryCount(0);
        DatasetScanTask saved = repository.save(task);
        eventPort.append(saved.getId(), null, DatasetScanEvent.SUBMIT.name().toLowerCase(),
                null, DatasetScanStatus.PENDING.wire(), "system", "import succeeded");
        log.info("[DATASET SCAN] created taskId={} datasetId={} ver={}", saved.getId(), datasetId, ver);
        dispatchIfScannerOnline(saved);
        return saved;
    }

    /** 有在线扫描节点则下发；否则保持 pending 等待重派。 */
    private void dispatchIfScannerOnline(DatasetScanTask task) {
        if (!commandPort.isScannerOnline(TenantContext.getTenantId())) {
            log.debug("[DATASET SCAN] no scanner online, task {} stays pending", task.getId());
            return;
        }
        commandPort.assignDatasetScanTask(new DatasetScanAssignment(
                task.getId().toString(), task.getDatasetId(), task.getDatasetVersion(),
                task.getStoragePrefix(), 86400));
    }

    /** 扫描节点上线后重派该租户 pending 任务。 */
    @Transactional
    public void redispatchPending(long tenantId) {
        for (DatasetScanTask task : repository.findByStatus(DatasetScanStatus.PENDING)) {
            dispatchIfScannerOnline(task);
        }
    }

    /** 取消扫描任务。 */
    @Transactional
    public DatasetScanTask cancel(Long taskId, String reason) {
        DatasetScanTask updated = transitions.transition(taskId, DatasetScanEvent.CANCEL,
                java.util.Map.of("finished_at", java.time.OffsetDateTime.now()), "user",
                reason == null ? "cancelled by user" : reason);
        commandPort.cancelTask(taskId.toString(), reason == null ? "cancelled" : reason);
        return updated;
    }
}
