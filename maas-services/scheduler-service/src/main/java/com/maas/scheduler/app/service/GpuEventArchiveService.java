/*
 * AI-MaaS - AI Model as a Service Platform
 * Copyright (c) 2026 清如许 <solomonxu@163.com>
 * SPDX-License-Identifier: Apache-2.0
 */

package com.maas.scheduler.app.service;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Service;

/**
 * GPU 事件归档：保留热表 90 天，超期事件批量迁移到归档表。
 *
 * <p>分层：app/service。归档是追加迁移，不在业务表上直接硬删；失败由下一次任务重试。</p>
 */
@Service
public class GpuEventArchiveService {

    private static final Logger log = LoggerFactory.getLogger(GpuEventArchiveService.class);

    private final JdbcTemplate jdbc;
    private final int retentionDays;
    private final int batchSize;

    public GpuEventArchiveService(
            JdbcTemplate jdbc,
            @Value("${maas.gpu.event.retention-days:90}") int retentionDays,
            @Value("${maas.gpu.event.archive-batch-size:5000}") int batchSize) {
        this.jdbc = jdbc;
        this.retentionDays = Math.max(1, retentionDays);
        this.batchSize = Math.max(100, batchSize);
    }

    /** 每日低峰归档。 */
    @Scheduled(cron = "${maas.gpu.event.archive-cron:0 15 3 * * *}")
    public void archive() {
        int moved = archiveOnce();
        if (moved > 0) {
            log.info("[GPU EVENT ARCHIVE] moved={} retentionDays={}", moved, retentionDays);
        }
    }

    /** 执行一次归档；返回迁移条数。 */
    public int archiveOnce() {
        int total = 0;
        while (true) {
            int moved = jdbc.update("""
                    WITH moved AS (
                        DELETE FROM gpu.gpu_event
                        WHERE id IN (
                            SELECT id FROM gpu.gpu_event
                            WHERE created_at < now() - make_interval(days => ?)
                            ORDER BY created_at
                            LIMIT ?
                        )
                        RETURNING *
                    )
                    INSERT INTO gpu.gpu_event_archive SELECT * FROM moved
                    """, retentionDays, batchSize);
            total += moved;
            if (moved < batchSize) {
                return total;
            }
        }
    }
}
