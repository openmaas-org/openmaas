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
 * 孤儿租约自动闭环：同一任务或同一 worker/runtime 已有更新活跃租约时，旧孤儿自动标记已释放。
 *
 * <p>只处理“已被替代”的孤儿，不做无差别自动释放；无法确认替代关系的孤儿仍需人工确认。</p>
 */
@Component
public class GpuOrphanSupersedeJob {

    private static final Logger log = LoggerFactory.getLogger(GpuOrphanSupersedeJob.class);

    private final JdbcTemplate jdbc;
    private final GpuLeaseService leaseService;
    private final boolean enabled;

    public GpuOrphanSupersedeJob(
            JdbcTemplate jdbc, GpuLeaseService leaseService,
            @Value("${maas.gpu.orphan.supersede.enabled:true}") boolean enabled) {
        this.jdbc = jdbc;
        this.leaseService = leaseService;
        this.enabled = enabled;
    }

    /** 周期检查被新租约替代的孤儿。 */
    @Scheduled(fixedDelayString = "${maas.gpu.orphan.supersede.interval-ms:60000}")
    public void supersede() {
        if (!enabled) {
            return;
        }
        List<Map<String, Object>> rows = jdbc.queryForList("""
                SELECT o.id, o.tenant_id
                FROM gpu.gpu_lease o
                WHERE o.state='ORPHANED'
                  AND EXISTS (
                    SELECT 1 FROM gpu.gpu_lease a
                    WHERE a.tenant_id=o.tenant_id
                      AND a.id<>o.id
                      AND a.state IN ('RESERVED','RUNNING')
                      AND a.created_at > o.created_at
                      AND (
                        a.task_id=o.task_id
                        OR (a.worker_id=o.worker_id
                            AND a.runtime_type=o.runtime_type
                            AND a.lease_type <> 'WORKER_BASE'
                            AND o.lease_type <> 'WORKER_BASE')
                      )
                  )
                ORDER BY o.created_at
                LIMIT 500
                """);
        if (rows.isEmpty()) {
            return;
        }
        Map<Long, List<Long>> byTenant = new HashMap<>();
        for (Map<String, Object> row : rows) {
            long tenantId = ((Number) row.get("tenant_id")).longValue();
            long id = ((Number) row.get("id")).longValue();
            byTenant.computeIfAbsent(tenantId, key -> new ArrayList<>()).add(id);
        }
        int count = 0;
        for (Map.Entry<Long, List<Long>> entry : byTenant.entrySet()) {
            count += leaseService.ackOrphans(entry.getKey(), entry.getValue(),
                    "superseded by active lease");
        }
        log.warn("[GPU ORPHAN SUPERSEDE] count={}", count);
    }
}
