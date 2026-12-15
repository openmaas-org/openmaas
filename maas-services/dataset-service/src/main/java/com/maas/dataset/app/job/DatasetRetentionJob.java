/*
 * AI-MaaS - AI Model as a Service Platform
 * Copyright (c) 2026 清如许 <solomonxu@163.com>
 * SPDX-License-Identifier: Apache-2.0
 */

package com.maas.dataset.app.job;

import com.maas.dataset.domain.entity.DatasetScanTask;
import com.maas.dataset.domain.repository.DatasetScanTaskRepository;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Component;

import java.time.OffsetDateTime;
import java.util.List;

/** 数据集扫描任务保留清理：清理超过保留天数的终态任务与事件（逻辑删除）。 */
@Component
public class DatasetRetentionJob {

    private static final Logger log = LoggerFactory.getLogger(DatasetRetentionJob.class);

    private final DatasetScanTaskRepository repository;
    private final JdbcTemplate jdbcTemplate;
    private final int retentionDays;
    private final boolean enabled;

    public DatasetRetentionJob(DatasetScanTaskRepository repository,
                               JdbcTemplate jdbcTemplate,
                               @Value("${maas.dataset.asset.retention-days:30}") int retentionDays,
                               @Value("${maas.dataset.asset.cleanup-enabled:true}") boolean enabled) {
        this.repository = repository;
        this.jdbcTemplate = jdbcTemplate;
        this.retentionDays = retentionDays;
        this.enabled = enabled;
    }

    /** 周期清理（默认每小时）。 */
    @Scheduled(fixedDelayString = "${maas.dataset.asset.cleanup-ms:3600000}")
    public void scan() {
        if (!enabled || retentionDays <= 0) {
            return;
        }
        OffsetDateTime cutoff = OffsetDateTime.now().minusDays(retentionDays);
        List<DatasetScanTask> expired = repository.listTerminalBefore(cutoff, 1000);
        if (expired.isEmpty()) {
            return;
        }
        List<Long> ids = expired.stream().map(DatasetScanTask::getId).toList();
        try {
            jdbcTemplate.update("DELETE FROM dataset_scan_event WHERE created_at < ?", cutoff);
        } catch (Exception ex) {  // noqa: BLE001
            log.warn("[DATASET CLEANUP] delete events failed: {}", ex.getMessage());
        }
        int deleted = repository.logicDeleteByIds(ids);
        log.info("[DATASET CLEANUP] removed {} expired scan task(s), retentionDays={}", deleted,
                retentionDays);
    }
}
