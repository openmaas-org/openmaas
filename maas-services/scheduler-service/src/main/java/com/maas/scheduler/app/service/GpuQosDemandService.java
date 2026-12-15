/*
 * AI-MaaS - AI Model as a Service Platform
 * Copyright (c) 2026 清如许 <solomonxu@163.com>
 * SPDX-License-Identifier: Apache-2.0
 */
package com.maas.scheduler.app.service;

import com.baomidou.mybatisplus.core.toolkit.IdWorker;
import com.maas.common.core.error.ErrorCode;
import com.maas.common.core.exception.BizException;
import com.maas.scheduler.adapter.web.dto.GpuQosDemandRequest;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Service;

import java.time.OffsetDateTime;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/**
 * GPU QoS demand 注册表：交互任务表达需求，批次任务在安全点查询并让出。
 *
 * <p>这不是显存租约，也不替代 GPU lease；只表达“当前有任务等待/占用 GPU”。
 * BATCH demand 仅用于可见性/准入，不触发 yield。</p>
 */
@Service
public class GpuQosDemandService {

    private static final String INTERACTIVE = "INTERACTIVE";
    private static final String BATCH = "BATCH";
    private static final int DEFAULT_PRIORITY = 50;
    private static final int DEFAULT_TTL_SECONDS = 90;

    private final JdbcTemplate jdbc;

    public GpuQosDemandService(JdbcTemplate jdbc) {
        this.jdbc = jdbc;
    }

    /**
     * 注册 demand；同一租户 taskId 幂等续期。
     *
     * @param tenantId 租户
     * @param request  demand 参数
     * @return 当前 demand 摘要
     */
    public Map<String, Object> register(long tenantId, GpuQosDemandRequest request) {
        if (request == null) {
            throw new BizException(ErrorCode.INVALID_PARAM, "request 不能为空");
        }
        String taskId = required(request.taskId(), "taskId", 160);
        String runtimeType = required(request.runtimeType(), "runtimeType", 64);
        String workerId = required(request.workerId(), "workerId", 128);
        String qosClass = normalizeClass(request.qosClass());
        int priority = request.priority() == null ? DEFAULT_PRIORITY : request.priority();
        if (priority < 0 || priority > 100) {
            throw new BizException(ErrorCode.INVALID_PARAM, "priority 必须在 0-100");
        }
        int ttl = request.ttlSeconds() == null ? DEFAULT_TTL_SECONDS : request.ttlSeconds();
        ttl = Math.max(10, Math.min(600, ttl));
        String nodeId = optional(request.nodeId(), 128, "nodeId");
        String pool = optional(request.pool(), 64, "pool");
        String reason = optional(request.reason(), 64, "reason");
        if (reason == null) {
            reason = "user-request";
        }
        if (request.deviceIndex() != null && request.deviceIndex() < 0) {
            throw new BizException(ErrorCode.INVALID_PARAM, "deviceIndex 不能为负");
        }
        OffsetDateTime now = OffsetDateTime.now();
        OffsetDateTime expires = now.plusSeconds(ttl);
        OffsetDateTime deadline = request.deadlineMs() == null ? null
                : now.plusNanos(request.deadlineMs() * 1_000_000L);
        Long existing = jdbc.query("""
                SELECT id FROM gpu.gpu_qos_demand WHERE tenant_id=? AND task_id=?
                """, rs -> rs.next() ? rs.getLong(1) : null, tenantId, taskId);
        long id = existing == null ? IdWorker.getId() : existing;
        if (existing == null) {
            jdbc.update("""
                    INSERT INTO gpu.gpu_qos_demand
                      (id, tenant_id, task_id, runtime_type, worker_id, qos_class,
                       node_id, device_index, pool, priority, deadline_at, reason,
                       expires_at, created_at, updated_at)
                    VALUES (?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?)
                    """, id, tenantId, taskId, runtimeType, workerId, qosClass,
                    nodeId, request.deviceIndex(), pool, priority, deadline, reason,
                    expires, now, now);
        } else {
            jdbc.update("""
                    UPDATE gpu.gpu_qos_demand SET runtime_type=?, worker_id=?, qos_class=?,
                      node_id=?, device_index=?, pool=?, priority=?,
                      deadline_at=COALESCE(?, deadline_at), reason=?, expires_at=?, updated_at=?
                    WHERE id=?
                    """, runtimeType, workerId, qosClass, nodeId, request.deviceIndex(),
                    pool, priority, deadline, reason, expires, now, id);
        }
        Map<String, Object> result = new LinkedHashMap<>();
        result.put("id", id);
        result.put("taskId", taskId);
        result.put("qosClass", qosClass);
        result.put("priority", priority);
        result.put("deadlineAt", deadline);
        result.put("expiresAt", expires);
        return result;
    }

    /** 续期；不改变 deadlineAt。 */
    public void heartbeat(long tenantId, long id, int ttlSeconds) {
        int ttl = Math.max(10, Math.min(600, ttlSeconds));
        int updated = jdbc.update("""
                UPDATE gpu.gpu_qos_demand SET expires_at=?, updated_at=?
                WHERE id=? AND tenant_id=? AND expires_at > now()
                """, OffsetDateTime.now().plusSeconds(ttl), OffsetDateTime.now(), id, tenantId);
        if (updated == 0) {
            throw new BizException(ErrorCode.NOT_FOUND, "GPU QoS demand 不存在或已过期");
        }
    }

    /** 释放。 */
    public void release(long tenantId, long id) {
        jdbc.update("DELETE FROM gpu.gpu_qos_demand WHERE id=? AND tenant_id=?", id, tenantId);
    }

    /**
     * 查询 demand；bounded scope 会同时匹配全局 demand。
     *
     * @param tenantId 租户
     * @param nodeId 节点过滤，可空
     * @param deviceIndex 设备过滤，可空
     * @param pool 资源池过滤，可空
     * @param qosClass 类型过滤，可空=全部
     * @return active/count/oldestAgeMs/demands
     */
    public Map<String, Object> state(long tenantId, String nodeId, Integer deviceIndex,
                                     String pool, String qosClass) {
        cleanupExpired();
        StringBuilder where = new StringBuilder(" WHERE tenant_id=? AND expires_at > now()");
        List<Object> args = new ArrayList<>();
        args.add(tenantId);
        if (qosClass != null && !qosClass.isBlank()) {
            where.append(" AND qos_class=?");
            args.add(normalizeClass(qosClass));
        }
        if (nodeId != null && !nodeId.isBlank()) {
            where.append(" AND (node_id IS NULL OR node_id=?)");
            args.add(nodeId.trim());
        }
        if (deviceIndex != null) {
            where.append(" AND (device_index IS NULL OR device_index=?)");
            args.add(deviceIndex);
        }
        if (pool != null && !pool.isBlank()) {
            where.append(" AND (pool IS NULL OR pool=?)");
            args.add(pool.trim());
        }
        List<Map<String, Object>> rows = jdbc.queryForList("""
                SELECT id, tenant_id, task_id, runtime_type, worker_id, qos_class,
                       node_id, device_index, pool, priority, deadline_at, reason,
                       expires_at, created_at, updated_at,
                       ROUND(EXTRACT(EPOCH FROM (now() - created_at)) * 1000)::bigint AS age_ms
                FROM gpu.gpu_qos_demand
                """ + where + " ORDER BY priority DESC, created_at", args.toArray());
        long oldestAgeMs = 0L;
        for (Map<String, Object> row : rows) {
            Object age = row.get("age_ms");
            if (age instanceof Number n) {
                oldestAgeMs = Math.max(oldestAgeMs, n.longValue());
            }
        }
        Map<String, Object> result = new LinkedHashMap<>();
        result.put("active", !rows.isEmpty());
        result.put("count", rows.size());
        result.put("oldestAgeMs", oldestAgeMs);
        result.put("demands", rows);
        return result;
    }

    /** 兼容旧交互查询：只返回 INTERACTIVE demand。 */
    public Map<String, Object> state(long tenantId) {
        return state(tenantId, null, null, null, INTERACTIVE);
    }

    /** 删除过期 demand；定时任务兜底。 */
    @Scheduled(fixedDelayString = "${maas.gpu.qos.cleanup-interval-ms:15000}")
    public void cleanupExpired() {
        jdbc.update("DELETE FROM gpu.gpu_qos_demand WHERE expires_at <= now()");
    }

    private static String required(String value, String name, int maxLength) {
        if (value == null || value.isBlank()) {
            throw new BizException(ErrorCode.INVALID_PARAM, name + " 不能为空");
        }
        String trimmed = value.trim();
        if (trimmed.length() > maxLength) {
            throw new BizException(ErrorCode.INVALID_PARAM, name + " 过长");
        }
        return trimmed;
    }

    private static String optional(String value, int maxLength, String name) {
        if (value == null || value.isBlank()) {
            return null;
        }
        String trimmed = value.trim();
        if (trimmed.length() > maxLength) {
            throw new BizException(ErrorCode.INVALID_PARAM, name + " 过长");
        }
        return trimmed;
    }

    private static String normalizeClass(String value) {
        if (value == null || value.isBlank()) {
            return INTERACTIVE;
        }
        String upper = value.trim().toUpperCase();
        if (!INTERACTIVE.equals(upper) && !BATCH.equals(upper)) {
            throw new BizException(ErrorCode.INVALID_PARAM, "qosClass 只能是 INTERACTIVE/BATCH");
        }
        return upper;
    }
}
