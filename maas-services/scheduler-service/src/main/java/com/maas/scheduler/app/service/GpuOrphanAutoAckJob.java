/*
 * AI-MaaS - AI Model as a Service Platform
 * Copyright (c) 2026 清如许 <solomonxu@163.com>
 * SPDX-License-Identifier: Apache-2.0
 */

package com.maas.scheduler.app.service;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Component;

/**
 * 孤儿租约自动确认策略：默认关闭，仅在配置显式开启后清理超龄孤儿。
 *
 * <p>只标记 RELEASED，不终止进程；仍保留 gpu_event 审计链路。</p>
 */
@Component
public class GpuOrphanAutoAckJob {

    /** 日志。 */
    private static final Logger log = LoggerFactory.getLogger(GpuOrphanAutoAckJob.class);

    /** 查询孤儿租约。 */
    private final JdbcTemplate jdbc;
    /** 租约确认。 */
    private final GpuLeaseService leaseService;
    /** 是否启用。 */
    private final boolean enabled;
    /** 孤儿超龄阈值（秒）。 */
    private final long graceSeconds;
    /** 审计原因。 */
    private final String reason;

    public GpuOrphanAutoAckJob(
            JdbcTemplate jdbc, GpuLeaseService leaseService,
            @Value("${maas.gpu.orphan.auto-ack.enabled:false}") boolean enabled,
            @Value("${maas.gpu.orphan.auto-ack.grace-seconds:1800}") long graceSeconds,
            @Value("${maas.gpu.orphan.auto-ack.reason:auto_orphan_ack}") String reason) {
        this.jdbc = jdbc;
        this.leaseService = leaseService;
        this.enabled = enabled;
        this.graceSeconds = Math.max(60, graceSeconds);
        this.reason = reason == null || reason.isBlank() ? "auto_orphan_ack" : reason;
    }

    /** 周期性处理超龄孤儿。 */
    @Scheduled(fixedDelayString = "${maas.gpu.orphan.auto-ack.interval-ms:300000}")
    public void ackExpiredOrphans() {
        if (!enabled) {
            return;
        }
        Map<Long, List<Long>> byTenant = new HashMap<>();
        List<Map<String, Object>> rows = jdbc.queryForList("""
                SELECT id, tenant_id FROM gpu.gpu_lease
                WHERE state='ORPHANED'
                  AND orphaned_at < now() - make_interval(secs => ?)
                ORDER BY orphaned_at
                LIMIT 500
                """, graceSeconds);
        for (Map<String, Object> row : rows) {
            long tenantId = ((Number) row.get("tenant_id")).longValue();
            long id = ((Number) row.get("id")).longValue();
            byTenant.computeIfAbsent(tenantId, key -> new ArrayList<>()).add(id);
        }
        int count = 0;
        for (Map.Entry<Long, List<Long>> entry : byTenant.entrySet()) {
            count += leaseService.ackOrphans(entry.getKey(), entry.getValue(),
                    reason + " (older than " + graceSeconds + "s)");
        }
        if (count > 0) {
            log.warn("[GPU ORPHAN AUTO ACK] count={} graceSeconds={}", count, graceSeconds);
        }
    }
}
