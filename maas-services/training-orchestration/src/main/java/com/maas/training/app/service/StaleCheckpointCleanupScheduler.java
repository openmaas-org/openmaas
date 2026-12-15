/*
 * AI-MaaS - AI Model as a Service Platform
 * Copyright (c) 2026 清如许 <solomonxu@163.com>
 * SPDX-License-Identifier: Apache-2.0
 */

package com.maas.training.app.service;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Component;

import java.time.OffsetDateTime;

/**
 * 失效检查点记录 TTL 回收。
 *
 * <p>分层：app。只删除 {@code stale=true} 且超过保留期的 DB 行；MinIO 对象已不存在，
 * 不涉及对象删除。清理后由 {@link TrainingCheckpointService} 重算 latest 指针。</p>
 */
@Component
public class StaleCheckpointCleanupScheduler {

    private static final Logger log = LoggerFactory.getLogger(StaleCheckpointCleanupScheduler.class);

    private final TrainingCheckpointService checkpointService;
    private final boolean enabled;
    private final int retentionDays;

    public StaleCheckpointCleanupScheduler(
            TrainingCheckpointService checkpointService,
            @Value("${maas.training.checkpoint.stale-cleanup-enabled:true}") boolean enabled,
            @Value("${maas.training.checkpoint.stale-retention-days:7}") int retentionDays) {
        this.checkpointService = checkpointService;
        this.enabled = enabled;
        this.retentionDays = retentionDays;
    }

    /** 每日回收一次（首启延迟 5 分钟）。 */
    @Scheduled(initialDelayString = "${maas.training.checkpoint.stale-cleanup-initial-delay-ms:300000}",
            fixedDelayString = "${maas.training.checkpoint.stale-cleanup-interval-ms:86400000}")
    public void cleanup() {
        if (!enabled || retentionDays <= 0) {
            return;
        }
        OffsetDateTime cutoff = OffsetDateTime.now().minusDays(retentionDays);
        int removed = checkpointService.cleanupStaleBefore(cutoff);
        if (removed > 0) {
            log.info("[CKPT GC] removed {} stale checkpoint row(s) older than {}d", removed, retentionDays);
        }
    }
}
