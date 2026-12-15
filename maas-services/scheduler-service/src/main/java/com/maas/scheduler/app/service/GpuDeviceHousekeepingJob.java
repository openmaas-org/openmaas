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
 * GPU 设备心跳保活（M2）：超过阈值无上报的卡标记 offline。
 *
 * <p>分层：app。约定「永不手动删除 gpu_device」，仅通过 {@code state} 变迁
 * （active/idle/unloaded/offline）反映设备生命周期；卡重新上报时由
 * {@link GpuIngestService} 自动恢复指标并回到活跃态。</p>
 */
@Component
public class GpuDeviceHousekeepingJob {

    private static final Logger log = LoggerFactory.getLogger(GpuDeviceHousekeepingJob.class);

    private final JdbcTemplate jdbc;
    /** 无上报判定为离线的阈值（秒），默认 300s。 */
    private final long offlineSeconds;

    public GpuDeviceHousekeepingJob(
            JdbcTemplate jdbc,
            @Value("${maas.gpu.device-offline-seconds:300}") long offlineSeconds) {
        this.jdbc = jdbc;
        this.offlineSeconds = offlineSeconds;
    }

    /**
     * 周期性标记离线设备（默认每 60s 扫描一次）。
     */
    @Scheduled(
            initialDelayString = "${maas.gpu.housekeeping-initial-delay-ms:30000}",
            fixedDelayString = "${maas.gpu.housekeeping-interval-ms:60000}")
    public void markOffline() {
        int updated = markOfflineNow();
        if (updated > 0) {
            log.info("[GPU HOUSEKEEPING] marked {} device(s) offline (no report > {}s)",
                    updated, offlineSeconds);
        }
    }

    /**
     * 执行一次离线标记。
     *
     * @return 被标记为 offline 的卡数量
     */
    public int markOfflineNow() {
        return jdbc.update("UPDATE gpu.gpu_device SET state='offline', updated_at=now()"
                        + " WHERE state <> 'offline' AND last_seen_at < now() - make_interval(secs => ?::double precision)",
                offlineSeconds);
    }
}
