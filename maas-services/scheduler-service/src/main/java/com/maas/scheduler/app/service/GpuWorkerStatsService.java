/*
 * AI-MaaS - AI Model as a Service Platform
 * Copyright (c) 2026 清如许 <solomonxu@163.com>
 * SPDX-License-Identifier: Apache-2.0
 */

package com.maas.scheduler.app.service;

import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Service;

/**
 * GPU worker 可观测性快照写入。
 *
 * <p>分层：app/service。计数为 worker 进程内累计值，重启后归零。</p>
 */
@Service
public class GpuWorkerStatsService {

    private final JdbcTemplate jdbc;

    public GpuWorkerStatsService(JdbcTemplate jdbc) {
        this.jdbc = jdbc;
    }

    /**
     * 覆盖 worker 最新快照。
     *
     * @param tenantId          租户
     * @param nodeId            节点
     * @param workerId          worker 标识
     * @param residentEndpoints 驻留 endpoint 数
     * @param cacheHits         缓存命中累计
     * @param cacheMisses       缓存未命中累计
     * @param cacheEvictions    缓存淘汰累计
     * @param idleUnloads       空闲卸载累计
     * @param guardUnloads      guard 卸载累计
     */
    public void upsert(long tenantId, String nodeId, String workerId, int residentEndpoints,
                       long cacheHits, long cacheMisses, long cacheEvictions,
                       long idleUnloads, long guardUnloads) {
        jdbc.update("""
                INSERT INTO gpu.gpu_worker_stats
                  (node_id, tenant_id, worker_id, resident_endpoints, cache_hits, cache_misses,
                   cache_evictions, idle_unloads, guard_unloads, updated_at)
                VALUES (?, ?, ?, ?, ?, ?, ?, ?, ?, now())
                ON CONFLICT (node_id) DO UPDATE SET
                  tenant_id=EXCLUDED.tenant_id, worker_id=EXCLUDED.worker_id,
                  resident_endpoints=EXCLUDED.resident_endpoints,
                  cache_hits=EXCLUDED.cache_hits, cache_misses=EXCLUDED.cache_misses,
                  cache_evictions=EXCLUDED.cache_evictions,
                  idle_unloads=EXCLUDED.idle_unloads, guard_unloads=EXCLUDED.guard_unloads,
                  updated_at=now()
                """, nodeId, tenantId, workerId, Math.max(0, residentEndpoints),
                Math.max(0, cacheHits), Math.max(0, cacheMisses), Math.max(0, cacheEvictions),
                Math.max(0, idleUnloads), Math.max(0, guardUnloads));
    }
}
