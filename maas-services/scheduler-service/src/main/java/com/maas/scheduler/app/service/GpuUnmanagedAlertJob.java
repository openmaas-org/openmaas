/*
 * AI-MaaS - AI Model as a Service Platform
 * Copyright (c) 2026 清如许 <solomonxu@163.com>
 * SPDX-License-Identifier: Apache-2.0
 */

package com.maas.scheduler.app.service;

import com.baomidou.mybatisplus.core.toolkit.IdWorker;
import com.maas.common.core.tenant.TenantContext;
import com.maas.scheduler.adapter.web.dto.GpuResponses;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Service;

/**
 * 未纳管告警：周期性检查实际占用与租约差，只告警不自动 kill。
 *
 * <p>分层：app。告警节流，避免每轮刷新都写事件。</p>
 */
@Service
public class GpuUnmanagedAlertJob {

    private static final Logger log = LoggerFactory.getLogger(GpuUnmanagedAlertJob.class);
    private static final long MIB = 1024L * 1024L;

    private final GpuUsageService usageService;
    private final JdbcTemplate jdbc;
    private final long thresholdMb;
    private final long throttleMs;
    private volatile long lastAlertAt;

    public GpuUnmanagedAlertJob(GpuUsageService usageService, JdbcTemplate jdbc,
                                @Value("${maas.gpu.unmanaged.threshold-mb:1024}")
                                long thresholdMb,
                                @Value("${maas.gpu.unmanaged.throttle-ms:300000}")
                                long throttleMs) {
        this.usageService = usageService;
        this.jdbc = jdbc;
        this.thresholdMb = Math.max(1, thresholdMb);
        this.throttleMs = Math.max(1000, throttleMs);
    }

    /** 周期检查；超过阈值写一条 gpu_event。 */
    @Scheduled(fixedDelayString = "${maas.gpu.unmanaged.check-interval-ms:60000}")
    public void check() {
        long now = System.currentTimeMillis();
        if (now - lastAlertAt < throttleMs) {
            return;
        }
        GpuResponses.UsageView usage = usageService.usage();
        long threshold = thresholdMb * MIB;
        if (usage.unmanagedBytes() < threshold) {
            return;
        }
        lastAlertAt = now;
        String reason = "unmanagedBytes=" + usage.unmanagedBytes()
                + " items=" + usage.unmanaged().size();
        log.warn("[GPU UNMANAGED] {}", reason);
        try {
            jdbc.update("""
                    INSERT INTO gpu_event (id, tenant_id, type, actor, reason, created_at)
                    VALUES (?, ?, 'unmanaged', 'system', ?, now())
                    """, IdWorker.getId(), TenantContext.getTenantId(), reason);
        } catch (Exception ex) {  // noqa: BLE001 - 告警写入失败不影响调度
            log.warn("[GPU UNMANAGED] audit failed: {}", ex.getMessage());
        }
    }
}
