/*
 * AI-MaaS - AI Model as a Service Platform
 * Copyright (c) 2026 清如许 <solomonxu@163.com>
 * SPDX-License-Identifier: Apache-2.0
 */

package com.maas.basemodel.app.job;

import com.maas.basemodel.domain.entity.ModelAssetScanTask;
import com.maas.basemodel.domain.repository.ModelAssetScanTaskRepository;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Component;

import java.time.OffsetDateTime;
import java.util.List;

/**
 * 基模收尾扫描任务保留清理：清理超过保留天数的终态任务与事件（逻辑删除）。
 *
 * <p>见规划 §5-13：扫描报告保留期与资产一致（可配置）。仅处理终态，不触碰 pending/running。</p>
 */
@Component
public class ModelAssetRetentionJob {

    private static final Logger log = LoggerFactory.getLogger(ModelAssetRetentionJob.class);

    private final ModelAssetScanTaskRepository repository;
    private final JdbcTemplate jdbcTemplate;
    private final int retentionDays;
    private final boolean enabled;

    public ModelAssetRetentionJob(ModelAssetScanTaskRepository repository,
                                  JdbcTemplate jdbcTemplate,
                                  @Value("${maas.model.asset.retention-days:30}") int retentionDays,
                                  @Value("${maas.model.asset.cleanup-enabled:true}") boolean enabled) {
        this.repository = repository;
        this.jdbcTemplate = jdbcTemplate;
        this.retentionDays = retentionDays;
        this.enabled = enabled;
    }

    /** 周期清理（默认每小时）。 */
    @Scheduled(fixedDelayString = "${maas.model.asset.cleanup-ms:3600000}")
    public void scan() {
        if (!enabled || retentionDays <= 0) {
            return;
        }
        OffsetDateTime cutoff = OffsetDateTime.now().minusDays(retentionDays);
        List<ModelAssetScanTask> expired = repository.listTerminalBefore(cutoff, 1000);
        if (expired.isEmpty()) {
            return;
        }
        List<Long> ids = expired.stream().map(ModelAssetScanTask::getId).toList();
        deleteExpiredEvents(cutoff);
        int deleted = repository.logicDeleteByIds(ids);
        log.info("[ASSET CLEANUP] removed {} expired scan task(s), retentionDays={}", deleted,
                retentionDays);
    }

    private void deleteExpiredEvents(OffsetDateTime cutoff) {
        try {
            jdbcTemplate.update("DELETE FROM model_asset_variant_event WHERE created_at < ?", cutoff);
        } catch (Exception ex) {  // noqa: BLE001
            log.warn("[ASSET CLEANUP] delete events failed: {}", ex.getMessage());
        }
    }
}
