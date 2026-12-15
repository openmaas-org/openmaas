/*
 * AI-MaaS - AI Model as a Service Platform
 * Copyright (c) 2026 清如许 <solomonxu@163.com>
 * SPDX-License-Identifier: Apache-2.0
 */

package com.maas.scheduler.app.service;

import com.maas.scheduler.adapter.web.dto.GpuResponses;
import java.time.OffsetDateTime;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Service;

/**
 * GPU 可观测性总览：租约状态、事件计数与 worker 缓存快照。
 *
 * <p>分层：app/service。事件窗口默认 24 小时，供 GPU 页面轻量仪表盘使用。</p>
 */
@Service
public class GpuObservabilityService {

    private final JdbcTemplate jdbc;

    public GpuObservabilityService(JdbcTemplate jdbc) {
        this.jdbc = jdbc;
    }

    /**
     * 汇总可观测性数据。
     *
     * @param tenantId    租户
     * @param windowHours 事件统计窗口（1-168 小时）
     * @return 总览
     */
    public GpuResponses.ObservabilityView summary(long tenantId, int windowHours) {
        int hours = Math.max(1, Math.min(168, windowHours));
        OffsetDateTime to = OffsetDateTime.now();
        OffsetDateTime from = to.minusHours(hours);
        GpuResponses.LeaseStats leases = leases(tenantId);
        GpuResponses.CacheStats cache = cache(tenantId);
        Map<String, Long> events = events(tenantId, from);
        List<GpuResponses.WorkerStatsView> workers = workers(tenantId);
        return new GpuResponses.ObservabilityView(from, to, leases, cache,
                events.getOrDefault("idle_unload", 0L),
                events.getOrDefault("guard_unload", 0L),
                events.getOrDefault("cache_eviction", 0L),
                events.getOrDefault("observed_mismatch", 0L), workers);
    }

    /** 活跃租约按状态计数。 */
    private GpuResponses.LeaseStats leases(long tenantId) {
        Map<String, Long> counts = new HashMap<>();
        jdbc.query("""
                SELECT state, count(*) AS total FROM gpu.gpu_lease
                WHERE tenant_id=? AND state IN ('QUEUED','RESERVED','RUNNING','RELEASING','ORPHANED')
                GROUP BY state
                """, rs -> {
            counts.put(rs.getString("state"), rs.getLong("total"));
        }, tenantId);
        long queued = counts.getOrDefault("QUEUED", 0L);
        long reserved = counts.getOrDefault("RESERVED", 0L);
        long running = counts.getOrDefault("RUNNING", 0L);
        long releasing = counts.getOrDefault("RELEASING", 0L);
        long orphaned = counts.getOrDefault("ORPHANED", 0L);
        return new GpuResponses.LeaseStats(queued, reserved, running, releasing, orphaned,
                queued + reserved + running + releasing + orphaned);
    }

    /** 聚合 worker 缓存累计计数。 */
    private GpuResponses.CacheStats cache(long tenantId) {
        GpuResponses.CacheStats empty = new GpuResponses.CacheStats(0, 0, 0, 0);
        List<GpuResponses.CacheStats> rows = jdbc.query("""
                SELECT COALESCE(sum(cache_hits), 0) AS hits,
                       COALESCE(sum(cache_misses), 0) AS misses,
                       COALESCE(sum(cache_evictions), 0) AS evictions
                FROM gpu.gpu_worker_stats WHERE tenant_id=?
                  AND updated_at >= now() - interval '10 minutes'
                """, (rs, i) -> {
            long hits = rs.getLong("hits");
            long misses = rs.getLong("misses");
            long total = hits + misses;
            return new GpuResponses.CacheStats(hits, misses, rs.getLong("evictions"),
                    total == 0 ? 0 : (double) hits / total);
        }, tenantId);
        return rows.isEmpty() ? empty : rows.get(0);
    }

    /** 窗口内事件按类型计数。 */
    private Map<String, Long> events(long tenantId, OffsetDateTime from) {
        Map<String, Long> counts = new HashMap<>();
        jdbc.query("""
                SELECT type, count(*) AS total FROM gpu.gpu_event
                WHERE tenant_id=? AND created_at >= ?
                  AND type IN ('idle_unload','guard_unload','cache_eviction','observed_mismatch')
                GROUP BY type
                """, rs -> {
            counts.put(rs.getString("type"), rs.getLong("total"));
        }, tenantId, from);
        return counts;
    }

    /** worker 最新快照。 */
    private List<GpuResponses.WorkerStatsView> workers(long tenantId) {
        return jdbc.query("""
                SELECT node_id, worker_id, resident_endpoints, cache_hits, cache_misses,
                       cache_evictions, idle_unloads, guard_unloads, updated_at
                FROM gpu.gpu_worker_stats WHERE tenant_id=?
                  AND updated_at >= now() - interval '10 minutes' ORDER BY node_id
                """, (rs, i) -> new GpuResponses.WorkerStatsView(
                rs.getString("node_id"), rs.getString("worker_id"),
                rs.getInt("resident_endpoints"), rs.getLong("cache_hits"),
                rs.getLong("cache_misses"), rs.getLong("cache_evictions"),
                rs.getLong("idle_unloads"), rs.getLong("guard_unloads"),
                rs.getObject("updated_at", OffsetDateTime.class)), tenantId);
    }
}
