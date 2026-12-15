/*
 * AI-MaaS - AI Model as a Service Platform
 * Copyright (c) 2026 清如许 <solomonxu@163.com>
 * SPDX-License-Identifier: Apache-2.0
 */

package com.maas.scheduler.app.service;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.maas.common.core.error.ErrorCode;
import com.maas.common.core.exception.BizException;
import com.maas.scheduler.app.support.Ids;
import java.util.Map;
import java.util.Set;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Service;

/**
 * GPU 调度事件写入：内部 runtime 事件与 scheduler 租约生命周期。
 *
 * <p>分层：app/service。事件统一落 {@code gpu.gpu_event}；租约事件使用
 * {@code type=lease}，并以 phase 区分阶段。</p>
 */
@Service
public class GpuEventService {

    private static final Logger log = LoggerFactory.getLogger(GpuEventService.class);
    private static final ObjectMapper JSON = new ObjectMapper();

    /** 允许内部 runtime/scheduler 上报的事件类型。 */
    private static final Set<String> ALLOWED_TYPES = Set.of(
            "idle_unload", "guard_unload", "cache_eviction", "observed_mismatch",
            "known_resident", "resident_loaded", "resident_unloaded");

    private final JdbcTemplate jdbc;

    public GpuEventService(JdbcTemplate jdbc) {
        this.jdbc = jdbc;
    }

    /**
     * 写入内部 runtime 事件。
     *
     * @param tenantId    租户
     * @param type        事件类型（白名单）
     * @param nodeId      节点
     * @param deviceIndex 卡序号，可空
     * @param actor       操作者
     * @param reason      原因
     * @param detail      详情，可空
     */
    public void record(long tenantId, String type, String nodeId, Integer deviceIndex,
                       String actor, String reason, Map<String, Object> detail) {
        record(tenantId, type, null, null, null, null, null, nodeId, deviceIndex,
                actor, reason, detail);
    }

    /**
     * 写入内部 runtime 事件，可挂到租约时间线。
     *
     * @param tenantId      租户
     * @param type          事件类型（白名单）
     * @param phase         展示阶段，可空
     * @param leaseId       租约 ID，可空
     * @param correlationId 关联 ID，可空
     * @param taskId        任务/端点 ID，可空
     * @param workerId      worker ID，可空
     * @param nodeId        节点
     * @param deviceIndex   卡序号，可空
     * @param actor         操作者
     * @param reason        原因
     * @param detail        详情，可空
     */
    public void record(long tenantId, String type, String phase, Long leaseId,
                       String correlationId, String taskId, String workerId,
                       String nodeId, Integer deviceIndex, String actor,
                       String reason, Map<String, Object> detail) {
        String normalized = type == null ? "" : type.trim();
        if (!ALLOWED_TYPES.contains(normalized)) {
            throw new BizException(ErrorCode.INVALID_PARAM, "不支持的事件类型: " + normalized);
        }
        if (nodeId == null || nodeId.isBlank()) {
            throw new BizException(ErrorCode.INVALID_PARAM, "事件节点不能为空");
        }
        insert(tenantId, normalized, phase, leaseId, correlationId, taskId, workerId,
                nodeId, deviceIndex, actor, reason, detail, "runtime");
        log.info("[GPU EVENT] type={} phase={} leaseId={} node={} device={} reason={}",
                normalized, phase, leaseId, nodeId, deviceIndex, reason);
    }

    /**
     * 写入 scheduler 生成的系统事件。
     *
     * @param tenantId 租户
     * @param type     事件类型（白名单）
     * @param nodeId   节点
     * @param deviceIndex 卡序号
     * @param reason   原因
     * @param detail   详情
     */
    public void recordSystem(long tenantId, String type, String nodeId, Integer deviceIndex,
                             String reason, Map<String, Object> detail) {
        String normalized = type == null ? "" : type.trim();
        if (!ALLOWED_TYPES.contains(normalized)) {
            throw new BizException(ErrorCode.INVALID_PARAM, "不支持的事件类型: " + normalized);
        }
        insert(tenantId, normalized, null, null, null, null, null, nodeId, deviceIndex,
                "system", reason, detail, "scheduler");
    }

    /**
     * 写入租约生命周期事件。
     *
     * @param tenantId     租户
     * @param phase        生命周期阶段
     * @param leaseId      租约 ID，可空（requested/queued）
     * @param correlationId 关联 ID
     * @param taskId       任务/端点 ID
     * @param workerId     worker ID
     * @param nodeId       节点，可空
     * @param deviceIndex  卡序号，可空
     * @param actor        操作者
     * @param reason       原因
     * @param detail       详情，可空
     */
    public void recordLease(long tenantId, String phase, Long leaseId, String correlationId,
                            String taskId, String workerId, String nodeId, Integer deviceIndex,
                            String actor, String reason, Map<String, Object> detail) {
        insert(tenantId, "lease", phase, leaseId, correlationId, taskId, workerId,
                nodeId, deviceIndex, actor, reason, detail, "scheduler");
        log.info("[GPU LEASE EVENT] phase={} leaseId={} correlation={} task={}",
                phase, leaseId, correlationId, taskId);
    }

    /** 统一插入；详情序列化失败不阻断事件。 */
    private void insert(long tenantId, String type, String phase, Long leaseId,
                        String correlationId, String taskId, String workerId,
                        String nodeId, Integer deviceIndex, String actor, String reason,
                        Map<String, Object> detail, String source) {
        String json = "{}";
        if (detail != null && !detail.isEmpty()) {
            try {
                json = JSON.writeValueAsString(detail);
            } catch (Exception ex) {  // noqa: BLE001 - 详情序列化失败不阻断事件
                log.warn("[GPU EVENT] detail serialize failed type={} phase={}: {}",
                        type, phase, ex.getMessage());
            }
        }
        jdbc.update("INSERT INTO gpu.gpu_event (id, tenant_id, type, phase, lease_id,"
                        + " correlation_id, task_id, worker_id, node_id, device_index,"
                        + " actor, reason, detail_json, source, created_at)"
                        + " VALUES (?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?::jsonb, ?, now())",
                Ids.next(), tenantId, type, phase, leaseId, correlationId, taskId, workerId,
                nodeId, deviceIndex, actor == null || actor.isBlank() ? "system" : actor,
                reason, json, source);
    }
}
