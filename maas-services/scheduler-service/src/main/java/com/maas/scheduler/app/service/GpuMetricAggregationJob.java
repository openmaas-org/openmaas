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
import org.springframework.stereotype.Component;

/**
 * GPU 指标 1 分钟聚合任务：将 gpu_metric 汇总到 gpu_metric_1m（幂等可重算），并按保留期清理。
 *
 * <p>每次重算最近 {@code lookback-minutes} 分钟，覆盖迟到样本；大范围趋势查询直接走聚合表。</p>
 */
@Component
public class GpuMetricAggregationJob {

    private static final Logger log = LoggerFactory.getLogger(GpuMetricAggregationJob.class);

    private final JdbcTemplate jdbc;
    private final int lookbackMinutes;
    private final int retentionDays;

    public GpuMetricAggregationJob(JdbcTemplate jdbc,
                                   @Value("${maas.gpu.metric.agg-lookback-minutes:3}") int lookbackMinutes,
                                   @Value("${maas.gpu.metric.agg-retention-days:30}") int retentionDays) {
        this.jdbc = jdbc;
        this.lookbackMinutes = Math.max(1, lookbackMinutes);
        this.retentionDays = Math.max(1, retentionDays);
    }

    /** 周期聚合（默认每分钟）。 */
    @Scheduled(initialDelayString = "${maas.gpu.metric.agg-initial-delay-ms:30000}",
            fixedDelayString = "${maas.gpu.metric.agg-interval-ms:60000}")
    public void aggregate() {
        try {
            int rows = jdbc.update("INSERT INTO gpu.gpu_metric_1m"
                    + " (time, tenant_id, node_id, device_index, avg_util, max_util, avg_mem_used,"
                    + " max_mem_used, avg_mem_util, avg_temp, max_temp, avg_power, max_power, sample_count, updated_at)"
                    + " SELECT date_trunc('minute', time), tenant_id, node_id, device_index,"
                    + " avg(util_percent), max(util_percent), avg(vram_used_bytes), max(vram_used_bytes),"
                    + " avg(memory_utilization), avg(temp_c), max(temp_c), avg(power_w), max(power_w),"
                    + " count(*), now()"
                    + " FROM gpu.gpu_metric"
                    + " WHERE time >= date_trunc('minute', now()) - make_interval(mins => ?)"
                    + " AND time < date_trunc('minute', now())"
                    + " GROUP BY 1, tenant_id, node_id, device_index"
                    + " ON CONFLICT (node_id, device_index, time) DO UPDATE SET"
                    + " avg_util=EXCLUDED.avg_util, max_util=EXCLUDED.max_util,"
                    + " avg_mem_used=EXCLUDED.avg_mem_used, max_mem_used=EXCLUDED.max_mem_used,"
                    + " avg_mem_util=EXCLUDED.avg_mem_util, avg_temp=EXCLUDED.avg_temp, max_temp=EXCLUDED.max_temp,"
                    + " avg_power=EXCLUDED.avg_power, max_power=EXCLUDED.max_power,"
                    + " sample_count=EXCLUDED.sample_count, updated_at=now()", lookbackMinutes);
            int deleted = jdbc.update("DELETE FROM gpu.gpu_metric_1m WHERE time < now() - make_interval(days => ?)",
                    retentionDays);
            if (deleted > 0) {
                log.info("[GPU AGG] up 1m rows={} purged={}", rows, deleted);
            }
        } catch (Exception ex) {  // noqa: BLE001
            log.warn("[GPU AGG] aggregate failed: {}", ex.getMessage());
        }
    }
}
