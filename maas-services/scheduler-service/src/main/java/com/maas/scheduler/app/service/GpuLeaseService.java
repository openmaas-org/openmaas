/*
 * AI-MaaS - AI Model as a Service Platform
 * Copyright (c) 2026 清如许 <solomonxu@163.com>
 * SPDX-License-Identifier: Apache-2.0
 */

package com.maas.scheduler.app.service;

import com.baomidou.mybatisplus.core.toolkit.IdWorker;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.maas.common.core.error.ErrorCode;
import com.maas.common.core.exception.BizException;
import com.maas.common.core.result.PageResult;
import com.maas.common.core.tenant.TenantContext;
import com.maas.common.web.security.UserContext;
import com.maas.scheduler.adapter.web.dto.GpuGovernorStatusResponse;
import com.maas.common.gpu.GpuLeaseRequest;
import com.maas.common.gpu.GpuLeaseResponse;
import com.maas.scheduler.adapter.web.dto.GpuLeaseView;
import com.maas.scheduler.adapter.web.dto.GpuResponses;
import com.maas.scheduler.infrastructure.rpc.TranslationIdleEvictor;
import io.micrometer.core.instrument.MeterRegistry;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Service;

import java.sql.ResultSet;
import java.sql.SQLException;
import java.time.Duration;
import java.time.OffsetDateTime;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.UUID;

/**
 * GPU 租约准入：优先级、有界队列、老化与租约生命周期。
 *
 * <p>这里的 lease 表示“显存预算准入租约”，与 model_cache 的
 * {@code [MODEL CACHE LEASE]}（模型文件缓存租约）不是同一类资源，日志前缀和字段刻意区分。</p>
 *
 * <p>分层：app/service。单节点阶段使用进程内互斥，后续多实例再引入分布式锁。</p>
 */
@Service
public class GpuLeaseService {

    private static final Logger log = LoggerFactory.getLogger(GpuLeaseService.class);
    private static final ObjectMapper JSON = new ObjectMapper();
    private static final long MIB = 1024L * 1024L;
    private static final Set<String> RELEASABLE_STATES =
            Set.of("RESERVED", "RUNNING", "RELEASING");

    private final JdbcTemplate jdbc;
    private final GpuQueryService query;
    private final TranslationIdleEvictor evictor;
    private final GpuBreakGlassService breakGlass;
    private final GpuEventService events;
    private final GpuTaskContextService taskContexts;
    private final boolean evictionEnabled;
    private final long headroomMb;
    private final int queueMaxLen;
    private final long agingStepMs;
    private final long imagegenOrphanMs;
    private final long translationOrphanMs;
    private final long defaultOrphanMs;
    private final long releaseDropThresholdMb;
    private final long observedMismatchMb;
    private final long heartbeatStaleMs;
    private final MeterRegistry meterRegistry;
    private final OffsetDateTime startedAt = OffsetDateTime.now();

    public GpuLeaseService(
            JdbcTemplate jdbc,
            GpuQueryService query,
            TranslationIdleEvictor evictor,
            GpuBreakGlassService breakGlass,
            GpuEventService events,
            GpuTaskContextService taskContexts,
            @Value("${maas.gpu.eviction.enabled:false}") boolean evictionEnabled,
            @Value("${maas.gpu.governor.headroom-mb:4096}") long headroomMb,
            @Value("${maas.gpu.governor.queue-max-len:50}") int queueMaxLen,
            @Value("${maas.gpu.governor.aging-step-ms:30000}") long agingStepMs,
            @Value("${maas.gpu.release.imagegen-orphan-ms:60000}") long imagegenOrphanMs,
            @Value("${maas.gpu.release.translation-orphan-ms:120000}") long translationOrphanMs,
            @Value("${maas.gpu.release.default-orphan-ms:120000}") long defaultOrphanMs,
            @Value("${maas.gpu.release.drop-threshold-mb:256}") long releaseDropThresholdMb,
            @Value("${maas.gpu.release.observed-mismatch-mb:512}") long observedMismatchMb,
            @Value("${maas.gpu.lease.heartbeat-stale-ms:180000}") long heartbeatStaleMs,
            MeterRegistry meterRegistry) {
        this.jdbc = jdbc;
        this.query = query;
        this.evictor = evictor;
        this.breakGlass = breakGlass;
        this.events = events;
        this.taskContexts = taskContexts;
        this.evictionEnabled = evictionEnabled;
        this.headroomMb = Math.max(0, headroomMb);
        this.queueMaxLen = Math.max(0, queueMaxLen);
        this.agingStepMs = Math.max(1, agingStepMs);
        this.imagegenOrphanMs = Math.max(1, imagegenOrphanMs);
        this.translationOrphanMs = Math.max(1, translationOrphanMs);
        this.defaultOrphanMs = Math.max(1, defaultOrphanMs);
        this.releaseDropThresholdMb = Math.max(1, releaseDropThresholdMb);
        this.observedMismatchMb = Math.max(1, observedMismatchMb);
        this.heartbeatStaleMs = Math.max(60_000, heartbeatStaleMs);
        this.meterRegistry = meterRegistry;
    }

    /** 记录 GPU 租约生命周期计数，供 Prometheus 与治理看板使用。 */
    private void count(String action, String result) {
        meterRegistry.counter("maas.gpu.lease.operation",
                "action", action, "result", result).increment();
    }

    /**
     * 申请租约；无容量且允许等待时进入有界队列。
     *
     * @param tenantId 租户
     * @param request 申请
     * @return 租约（QUEUED 或 RESERVED）
     */
    public synchronized GpuLeaseResponse acquire(long tenantId, GpuLeaseRequest request) {
        GpuLeaseResponse existing = activeByTask(tenantId, request.taskId());
        if (existing != null) {
            if ("RELEASING".equals(existing.state())
                    && request.workerId().equals(existing.workerId())) {
                // 同一 worker 重新申请同一驻留任务，说明旧模型已卸载；
                // 释放对账尚未完成时先由 runtime 语义闭环，避免唯一索引 409。
                confirmRuntimeRelease(tenantId, existing.id(), "reacquire after runtime unload");
                existing = null;
            } else if ("RELEASING".equals(existing.state())) {
                count("acquire", "rejected");
                throw new BizException(ErrorCode.MODEL_SERVICE_NOT_READY,
                        "GPU 租约正在释放确认中，请稍后重试");
            }
            if (existing != null) {
                count("acquire", "idempotent");
                return existing;
            }
        }
        recordLeaseEvent(tenantId, "requested", null, request.taskId(), request.taskId(),
                request.workerId(), request.nodeId(), null, "system", "lease requested",
                Map.of("requiredMb", request.requiredMb(), "priority", request.priority(),
                        "leaseType", leaseType(request.leaseType())));
        Reservation reservation = reservation(tenantId, request.runtimeType());
        int ttlSeconds = effectiveTtl(request, reservation);
        List<GpuResponses.NodeView> nodes = targetNodes(query.latest(), request.nodeId());
        if (request.nodeId() != null && !request.nodeId().isBlank() && nodes.isEmpty()) {
            throw new BizException(ErrorCode.NOT_FOUND,
                    "GPU 节点不存在或不可用: " + request.nodeId());
        }
        Allocation allocation = request.exclusive()
                ? findExclusive(nodes, tenantId, request.requiredMb())
                : find(nodes, reservedByDevice(tenantId, nodes), request.requiredMb());
        if (allocation != null) {
            count("acquire", "reserved");
            return insertReserved(tenantId, request, allocation, reservation != null,
                    false, ttlSeconds);
        }
        // 不在申请请求线程内做驱逐/等待：无容量立即入队，由 promoteQueued 后台推进。
        // 这样 acquire 的 HTTP 响应不会被 15s 的 inventory 轮询拖慢。
        if (!request.exclusive() && allowBreakGlass(tenantId, request)) {
            Allocation fallback = find(nodes, reservedByDevice(tenantId, nodes),
                    request.requiredMb(), 0);
            if (fallback != null) {
                count("acquire", "break_glass");
                return insertReserved(tenantId, request, fallback, false, true, ttlSeconds);
            }
        }
        if (request.maxWaitMs() <= 0) {
            count("acquire", "rejected");
            throw new BizException(ErrorCode.MODEL_SERVICE_UNAVAILABLE,
                    "GPU 显存不足：需要 " + request.requiredMb() + " MiB + headroom "
                            + headroomMb + " MiB");
        }
        if (queueMaxLen > 0 && queuedCount(tenantId) >= queueMaxLen) {
            count("acquire", "queue_full");
            throw new BizException(ErrorCode.GPU_QUEUE_FULL,
                    "GPU 准入队列已满，请稍后重试");
        }
        count("acquire", "queued");
        return insertQueued(tenantId, request, reservation != null, ttlSeconds);
    }

    /**
     * 查询租约。
     *
     * @param tenantId 租户
     * @param id 租约 ID
     * @return 租约，不存在返回 null
     */
    public GpuLeaseResponse get(long tenantId, long id) {
        List<GpuLeaseResponse> rows = jdbc.query("""
                SELECT * FROM gpu_lease WHERE id=? AND tenant_id=?
                """, (rs, rowNum) -> map(rs), id, tenantId);
        return rows.isEmpty() ? null : rows.get(0);
    }

    /**
     * 租约列表，供管理面展示。
     *
     * @param tenantId 租户
     * @param state 状态，可空
     * @param limit 最大条数
     * @return 租约列表
     */
    public List<GpuLeaseResponse> leases(long tenantId, String state, int limit) {
        String normalized = state == null ? "" : state.trim().toUpperCase();
        int max = Math.max(1, Math.min(500, limit));
        if ("ACTIVE".equals(normalized)) {
            return jdbc.query("""
                    SELECT * FROM gpu_lease
                    WHERE tenant_id=?
                      AND state IN ('QUEUED','RESERVED','RUNNING','RELEASING','ORPHANED')
                    ORDER BY created_at DESC LIMIT ?
                    """, (rs, rowNum) -> map(rs), tenantId, max);
        }
        return jdbc.query("""
                SELECT * FROM gpu_lease
                WHERE tenant_id=? AND (?='' OR state=?)
                ORDER BY created_at DESC LIMIT ?
                """, (rs, rowNum) -> map(rs), tenantId, normalized, normalized, max);
    }

    /**
     * 租约展示列表：附带任务实际占用与设备占用。
     *
     * @param tenantId 租户
     * @param state    状态，可空
     * @param limit    最大条数
     * @return 展示视图
     */
    public List<GpuLeaseView> leaseViews(long tenantId, String state, int limit) {
        return enrichViews(tenantId, leases(tenantId, state, limit));
    }

    /** 将基础租约批量补全实际/设备/任务上下文。 */
    private List<GpuLeaseView> enrichViews(long tenantId, List<GpuLeaseResponse> items) {
        Map<String, Long> allocationUsage = runningAllocationUsage(tenantId);
        Map<String, long[]> deviceUsage = deviceUsage(tenantId);
        Map<String, String> hostnames = nodeHostnames(tenantId);
        List<GpuLeaseView> views = new ArrayList<>(items.size());
        for (GpuLeaseResponse lease : items) {
            long[] device = deviceUsage.get(deviceKey(lease.nodeId(), lease.deviceIndex()));
            views.add(GpuLeaseView.from(lease,
                    allocationUsage.get(allocationKey(lease.runtimeType(), lease.taskId())),
                    device == null ? null : device[0], device == null ? null : device[1],
                    hostnames.get(lease.nodeId())));
        }
        return taskContexts.enrich(tenantId, views);
    }

    /**
     * 服务端搜索租约：支持任务、worker、节点、容器、PID 与已落库任务上下文。
     *
     * @param tenantId 租户
     * @param state    状态；ACTIVE 表示活跃集合
     * @param page     页码
     * @param size     每页条数
     * @param q        搜索词
     * @return 分页租约视图
     */
    public PageResult<GpuLeaseView> searchLeaseViews(long tenantId, String state,
                                                     int page, int size, String q) {
        int p = Math.max(1, page);
        int s = Math.max(1, Math.min(200, size));
        String normalized = state == null ? "" : state.trim().toUpperCase();
        String query = q == null ? "" : q.trim();
        StringBuilder where = new StringBuilder(" WHERE l.tenant_id=?");
        List<Object> args = new ArrayList<>();
        args.add(tenantId);
        if (!normalized.isBlank()) {
            if ("ACTIVE".equals(normalized)) {
                where.append(" AND l.state IN ('QUEUED','RESERVED','RUNNING','RELEASING','ORPHANED')");
            } else {
                where.append(" AND l.state=?");
                args.add(normalized);
            }
        }
        if (!query.isBlank()) {
            where.append(" AND (l.task_id ILIKE ? OR l.worker_id ILIKE ? OR l.node_id ILIKE ?")
                    .append(" OR l.container_id ILIKE ? OR l.owner_pid::text ILIKE ?")
                    .append(" OR EXISTS (SELECT 1 FROM gpu.gpu_task_context c")
                    .append(" WHERE c.tenant_id=l.tenant_id")
                    .append(" AND (c.task_id=l.task_id OR (c.worker_id=l.worker_id")
                    .append(" AND l.runtime_type LIKE '%imagegen%'))")
                    .append(" AND (c.title ILIKE ? OR c.subtitle ILIKE ? OR c.task_id ILIKE ?)))");
            String pattern = "%" + query + "%";
            for (int i = 0; i < 8; i++) {
                args.add(pattern);
            }
        }
        String from = " FROM gpu.gpu_lease l" + where;
        Long total = jdbc.queryForObject("SELECT count(*)" + from, Long.class, args.toArray());
        List<Object> pageArgs = new ArrayList<>(args);
        pageArgs.add(s);
        pageArgs.add((p - 1) * s);
        List<GpuLeaseResponse> items = jdbc.query("SELECT l.*" + from
                + " ORDER BY l.created_at DESC LIMIT ? OFFSET ?", (rs, rowNum) -> map(rs),
                pageArgs.toArray());
        return PageResult.of(p, s, total == null ? 0 : total, enrichViews(tenantId, items));
    }

    /**
     * 单个租约展示视图。
     *
     * @param tenantId 租户
     * @param id       租约 ID
     * @return 展示视图，不存在返回 null
     */
    public GpuLeaseView leaseView(long tenantId, long id) {
        GpuLeaseResponse lease = get(tenantId, id);
        if (lease == null) {
            return null;
        }
        long[] device = deviceUsage(tenantId).get(deviceKey(lease.nodeId(), lease.deviceIndex()));
        GpuLeaseView view = GpuLeaseView.from(lease,
                runningAllocationUsage(tenantId).get(allocationKey(lease.runtimeType(), lease.taskId())),
                device == null ? null : device[0], device == null ? null : device[1],
                nodeHostnames(tenantId).get(lease.nodeId()));
        return taskContexts.enrich(tenantId, List.of(view)).get(0);
    }

    /** 运行中任务的分配占用（按运行时 + taskId）。 */
    private Map<String, Long> runningAllocationUsage(long tenantId) {
        Map<String, Long> rows = new HashMap<>();
        jdbc.query("""
                SELECT runtime_type, task_id, vram_used_bytes
                FROM gpu.gpu_allocation
                WHERE tenant_id=? AND status='running'
                ORDER BY updated_at DESC
                """, rs -> {
            rows.putIfAbsent(allocationKey(rs.getString("runtime_type"), rs.getString("task_id")),
                    rs.getLong("vram_used_bytes"));
        }, tenantId);
        return rows;
    }

    /** 设备实际/总显存（按节点 + GPU）。 */
    private Map<String, long[]> deviceUsage(long tenantId) {
        Map<String, long[]> rows = new HashMap<>();
        jdbc.query("""
                SELECT node_id, device_index, vram_used_bytes, vram_total_bytes
                FROM gpu.gpu_device WHERE tenant_id=?
                """, rs -> {
            rows.put(deviceKey(rs.getString("node_id"), rs.getInt("device_index")),
                    new long[]{rs.getLong("vram_used_bytes"), rs.getLong("vram_total_bytes")});
        }, tenantId);
        return rows;
    }

    /** 节点主机名映射。 */
    private Map<String, String> nodeHostnames(long tenantId) {
        Map<String, String> rows = new HashMap<>();
        jdbc.query("""
                SELECT node_id, hostname FROM gpu.gpu_device WHERE tenant_id=?
                """, rs -> {
            String hostname = rs.getString("hostname");
            if (hostname != null && !hostname.isBlank()) {
                rows.putIfAbsent(rs.getString("node_id"), hostname);
            }
        }, tenantId);
        return rows;
    }

    /** 任务占用键。 */
    private static String allocationKey(String runtimeType, String taskId) {
        return (runtimeType == null ? "" : runtimeType) + "|" + (taskId == null ? "" : taskId);
    }

    /** 设备键。 */
    private static String deviceKey(String nodeId, int deviceIndex) {
        return (nodeId == null ? "" : nodeId) + "#" + deviceIndex;
    }

    /**
     * 运行时确认模型已卸载：将 RELEASING/ORPHANED 租约直接闭环。
     *
     * <p>用于 CPU/dry-run 或显存读数不可用场景：worker 已完成卸载并显式上报，
     * 不能仅因设备显存差未达到阈值而误判孤儿。异常退出没有该事件，仍由心跳/释放超时发现。</p>
     *
     * @param tenantId 租户
     * @param leaseId  租约 ID
     * @param reason   卸载原因
     * @return 是否完成闭环
     */
    public synchronized boolean confirmRuntimeRelease(long tenantId, long leaseId, String reason) {
        GpuLeaseResponse lease = get(tenantId, leaseId);
        if (lease == null || !Set.of("RELEASING", "ORPHANED").contains(lease.state())) {
            return false;
        }
        OffsetDateTime now = OffsetDateTime.now();
        String normalized = reason == null || reason.isBlank() ? "runtime_unloaded" : reason.trim();
        int updated = jdbc.update("""
                UPDATE gpu_lease
                SET state='RELEASED', released_at=?, last_verified_at=?, updated_at=?, reason=?
                WHERE id=? AND tenant_id=? AND state IN ('RELEASING','ORPHANED')
                """, now, now, now, normalized, leaseId, tenantId);
        if (updated == 0) {
            return false;
        }
        Long used = deviceUsedMb(lease.nodeId(), lease.deviceIndex());
        Long actualDrop = lease.releaseBaselineMb() != null && used != null
                ? Math.max(0L, lease.releaseBaselineMb() - used) : null;
        Map<String, Object> detail = new HashMap<>();
        detail.put("verifiedBy", "runtime");
        detail.put("reason", normalized);
        if (actualDrop != null) {
            detail.put("actualDropMb", actualDrop);
        }
        recordLeaseEvent(tenantId, "released", leaseId, lease.taskId(), lease.taskId(),
                lease.workerId(), lease.nodeId(), lease.deviceIndex(), "system",
                "runtime confirmed unload", detail);
        log.info("[GPU LEASE] runtime release confirmed leaseId={} reason={} actualDropMb={}",
                leaseId, normalized, actualDrop);
        return true;
    }

    /**
     * 管理员确认清理孤儿租约；只允许 ORPHANED。
     *
     * @param tenantId 租户
     * @param id 租约 ID
     * @param reason 确认原因
     * @return 更新后的租约
     */
    public synchronized GpuLeaseResponse ackOrphan(long tenantId, long id, String reason) {
        GpuLeaseResponse lease = get(tenantId, id);
        if (lease == null) {
            throw new BizException(ErrorCode.NOT_FOUND, "GPU 租约不存在");
        }
        if (!"ORPHANED".equals(lease.state())) {
            throw new BizException(ErrorCode.INVALID_PARAM, "仅 ORPHANED 租约可确认清理");
        }
        OffsetDateTime now = OffsetDateTime.now();
        String ackReason = reason == null || reason.isBlank() ? "orphan_ack" : reason.trim();
        int updated = jdbc.update("""
                UPDATE gpu_lease
                SET state='RELEASED', released_at=?, last_verified_at=?, updated_at=?, reason=?
                WHERE id=? AND tenant_id=? AND state='ORPHANED'
                """, now, now, now, ackReason, id, tenantId);
        if (updated == 0) {
            throw new BizException(ErrorCode.INVALID_PARAM, "租约状态已变化，请刷新后重试");
        }
        recordLeaseEvent(tenantId, "orphan_acked", id, lease.taskId(), lease.taskId(),
                lease.workerId(), lease.nodeId(), lease.deviceIndex(), actor(),
                ackReason, Map.of());
        auditAck(lease, ackReason);
        log.warn("[GPU LEASE] ack orphan leaseId={} actor={} reason={}",
                id, actor(), ackReason);
        return get(tenantId, id);
    }

    /**
     * 批量确认清理孤儿租约。
     *
     * @param tenantId 租户
     * @param ids      租约 ID
     * @param reason   原因
     * @return 实际确认数量
     */
    public synchronized int ackOrphans(long tenantId, List<Long> ids, String reason) {
        int count = 0;
        for (Long id : ids) {
            if (id != null) {
                ackOrphan(tenantId, id, reason);
                count++;
            }
        }
        return count;
    }

    /** 记录孤儿确认审计。 */
    private void auditAck(GpuLeaseResponse lease, String reason) {
        try {
            jdbc.update("""
                    INSERT INTO gpu_event (id, tenant_id, type, allocation_id, node_id,
                                           device_index, actor, reason, created_at)
                    VALUES (?, ?, 'lease_ack', ?, ?, ?, ?, ?, now())
                    """, IdWorker.getId(), TenantContext.getTenantId(), lease.id(),
                    lease.nodeId(), lease.deviceIndex(), actor(), reason);
        } catch (Exception ex) {  // noqa: BLE001 - 审计失败不影响确认
            log.warn("[GPU LEASE] ack audit failed leaseId={}: {}", lease.id(), ex.getMessage());
        }
    }

    private static String actor() {
        UserContext ctx = UserContext.get();
        if (ctx == null) {
            return "api";
        }
        return ctx.getUsername() == null ? "user:" + ctx.getUserId() : ctx.getUsername();
    }

    /**
     * 续租。
     *
     * @param id 租约 ID
     * @param fencingToken 租约 token
     * @param ttlSeconds 新 TTL
     */
    public void heartbeat(long id, String fencingToken, int ttlSeconds) {
        ReleaseTarget target = releaseTarget(id, fencingToken);
        if (target == null || !Set.of("RESERVED", "RUNNING").contains(target.state())) {
            throw new BizException(ErrorCode.NOT_FOUND, "GPU 租约不存在或已过期");
        }
        OffsetDateTime now = OffsetDateTime.now();
        Long usedMb = deviceUsedMb(target.nodeId(), target.deviceIndex());
        Reservation reservation = reservation(target.tenantId(), target.runtimeType());
        int effectiveTtl = reservation == null ? ttlSeconds
                : Math.max(ttlSeconds, reservation.ttlSeconds());
        int updated = jdbc.update("""
                UPDATE gpu_lease
                SET heartbeat_at=?, expires_at=?, release_baseline_mb=COALESCE(?, release_baseline_mb),
                    updated_at=?
                WHERE id=? AND fencing_token=? AND state IN ('RESERVED','RUNNING')
                  AND expires_at > now()
                """, now, now.plusSeconds(Math.max(1, effectiveTtl)), usedMb, now,
                id, fencingToken);
        if (updated == 0) {
            throw new BizException(ErrorCode.NOT_FOUND, "GPU 租约不存在或已过期");
        }
    }

    /**
     * 释放或取消租约；进入 RELEASING 等待 inventory 验证。
     *
     * @param id 租约 ID
     * @param fencingToken 租约 token
     * @param reason 原因
     */
    public synchronized void release(long id, String fencingToken, String reason) {
        release(id, fencingToken, reason, null);
    }

    /**
     * 释放或取消租约，并记录 worker 上报的实际释放量。
     *
     * @param id 租约 ID
     * @param fencingToken 租约 token
     * @param reason 原因
     * @param observedReleasedMb worker 上报的释放 MiB，可空
     */
    public synchronized void release(long id, String fencingToken, String reason,
                                     Long observedReleasedMb) {
        ReleaseTarget target = releaseTarget(id, fencingToken);
        if (target == null) {
            return;
        }
        if ("QUEUED".equals(target.state())) {
            cancelQueued(id, fencingToken, reason);
            return;
        }
        if (!RELEASABLE_STATES.contains(target.state())) {
            return;
        }
        OffsetDateTime now = OffsetDateTime.now();
        Long baseline = target.baselineMb();
        if (baseline == null) {
            Long current = deviceUsedMb(target.nodeId(), target.deviceIndex());
            baseline = current == null ? null : current
                    + (observedReleasedMb != null ? observedReleasedMb : 0);
        }
        int updated = jdbc.update("""
                UPDATE gpu_lease
                SET state='RELEASING',
                    release_requested_at=COALESCE(release_requested_at, ?),
                    release_baseline_mb=COALESCE(release_baseline_mb, ?),
                    observed_mb=COALESCE(?, observed_mb),
                    reason=?, updated_at=?
                WHERE id=? AND fencing_token=?
                  AND state IN ('RESERVED','RUNNING','RELEASING')
                """, now, baseline, observedReleasedMb, reason, now, id, fencingToken);
        if (updated > 0) {
            count("release", "requested");
            recordLeaseEvent(target.tenantId(), "release_requested", id, target.taskId(),
                    target.taskId(), target.workerId(), target.nodeId(), target.deviceIndex(),
                    "system", reason,
                    Map.of("observedMb", observedReleasedMb == null ? 0 : observedReleasedMb,
                            "baselineMb", baseline == null ? 0 : baseline));
            log.info("[GPU LEASE] release requested leaseId={} reason={} observedMb={} baselineMb={}",
                    id, reason, observedReleasedMb, baseline);
        }
    }

    /**
     * 管理面取消排队租约；不终止 worker，仅放弃未开始的准入。
     *
     * @param tenantId 租户
     * @param id 租约 ID
     * @param reason 原因
     */
    public synchronized void cancelQueuedLease(long tenantId, long id, String reason) {
        GpuLeaseResponse lease = get(tenantId, id);
        if (lease == null) {
            throw new BizException(ErrorCode.NOT_FOUND, "GPU 租约不存在");
        }
        if (!"QUEUED".equals(lease.state())) {
            throw new BizException(ErrorCode.INVALID_PARAM, "仅排队中的租约可以取消");
        }
        OffsetDateTime now = OffsetDateTime.now();
        int updated = jdbc.update("""
                UPDATE gpu_lease
                SET state='CANCELLED', released_at=?, updated_at=?, reason=?
                WHERE id=? AND tenant_id=? AND state='QUEUED'
                """, now, now, reason, id, tenantId);
        if (updated == 0) {
            throw new BizException(ErrorCode.INVALID_PARAM, "租约状态已变化，请刷新后重试");
        }
        count("release", "cancelled");
        recordLeaseEvent(tenantId, "cancelled", id, lease.taskId(), lease.taskId(),
                lease.workerId(), null, null, "api", reason, Map.of());
        log.info("[GPU LEASE] cancelled leaseId={} reason={} actor=api", id, reason);
        promoteQueuedLocked();
    }

    /** 取消排队中的租约。 */
    private void cancelQueued(long id, String fencingToken, String reason) {
        OffsetDateTime now = OffsetDateTime.now();
        int updated = jdbc.update("""
                UPDATE gpu_lease
                SET state='CANCELLED', released_at=?, updated_at=?, reason=?
                WHERE id=? AND fencing_token=? AND state='QUEUED'
                """, now, now, reason, id, fencingToken);
        if (updated > 0) {
            recordLeaseEvent(tenantOf(id), "cancelled", id, taskIdOf(id), taskIdOf(id),
                    workerIdOf(id), null, null, "system", reason, Map.of());
            log.info("[GPU LEASE] cancelled leaseId={} reason={}", id, reason);
        }
        promoteQueuedLocked();
    }

    /**
     * 无副作用准入预检：不创建/变更租约，仅按当前实际显存与已预留租约判断。
     *
     * @param tenantId    租户
     * @param runtimeType 运行时类型
     * @param requiredMb  所需显存 MiB
     * @return 预检结果
     */
    /**
     * 无副作用准入预检（兼容无节点参数）。
     */
    public com.maas.scheduler.adapter.web.dto.GpuPreflightResponse preflight(
            long tenantId, String runtimeType, int requiredMb) {
        return preflight(tenantId, runtimeType, requiredMb, null);
    }

    /**
     * 无副作用准入预检；可指定目标节点。
     */
    public com.maas.scheduler.adapter.web.dto.GpuPreflightResponse preflight(
            long tenantId, String runtimeType, int requiredMb, String nodeId) {
        if (requiredMb <= 0) {
            throw new BizException(ErrorCode.INVALID_PARAM, "requiredMb 必须大于 0");
        }
        List<GpuResponses.NodeView> all = query.nodes();
        List<GpuResponses.NodeView> nodes = targetNodes(all, nodeId);
        var reserved = reservedByDevice(tenantId, nodes);
        Allocation allocation = find(nodes, reserved, requiredMb);
        long maxFree = 0;
        for (GpuResponses.NodeView node : nodes) {
            for (GpuResponses.DeviceView device : node.gpus()) {
                if ("offline".equalsIgnoreCase(device.state())) {
                    continue;
                }
                long free = device.vramFreeBytes() / MIB
                        - reserved.getOrDefault(key(node.nodeId(), device.deviceIndex()), 0L);
                maxFree = Math.max(maxFree, free);
            }
        }
        if (allocation == null) {
            String reason = nodes.isEmpty()
                    ? "GPU 节点不存在或不可用: " + nodeId
                    : "GPU 显存不足：需要 " + requiredMb + " MiB + headroom " + headroomMb + " MiB";
            return new com.maas.scheduler.adapter.web.dto.GpuPreflightResponse(
                    false, requiredMb, maxFree, "", -1, reason);
        }
        return new com.maas.scheduler.adapter.web.dto.GpuPreflightResponse(
                true, requiredMb, allocation.freeMb(), allocation.nodeId(),
                allocation.deviceIndex(), null);
    }

    /** 按目标节点过滤；目标不存在时返回空列表。 */
    private List<GpuResponses.NodeView> targetNodes(List<GpuResponses.NodeView> nodes,
                                                     String nodeId) {
        if (nodeId == null || nodeId.isBlank()) {
            return nodes;
        }
        return nodes.stream().filter(node -> nodeId.equals(node.nodeId())).toList();
    }

    /**
     * 当前状态。
     *
     * @param tenantId 租户
     * @return 快照
     */
    public GpuGovernorStatusResponse status(long tenantId) {
        List<GpuLeaseResponse> queued = queuedLeases(tenantId);
        return new GpuGovernorStatusResponse(query.latest(), activeLeases(tenantId),
                releasingLeases(tenantId), orphanedLeases(tenantId), queued, queued.size());
    }

    /**
     * 按优先级 + 等待老化晋升队列。
     */
    @Scheduled(fixedDelayString = "${maas.gpu.governor.promote-interval-ms:1000}")
    public void promoteQueued() {
        // 驱逐是外部 HTTP 调用，不放在租约锁内；先触发一次，再进入同步晋升。
        if (evictionEnabled && !queuedLeases(0).isEmpty() && evictor.evictIdle()) {
            pauseForInventory();
        }
        promoteQueuedLocked();
    }

    /** 在租约锁内按优先级晋升队列；调用方必须已处理驱逐。 */
    private synchronized void promoteQueuedLocked() {
        List<GpuLeaseResponse> rows = queuedLeases(0);
        if (rows.isEmpty()) {
            return;
        }
        OffsetDateTime now = OffsetDateTime.now();
        rows.sort(Comparator
                .comparingLong((GpuLeaseResponse item) -> effectivePriority(item, now))
                .reversed()
                .thenComparing(GpuLeaseResponse::queuedAt));
        List<GpuResponses.NodeView> nodes = query.nodes();
        var reserved = reservedByDeviceAll(nodes);
        for (GpuLeaseResponse item : rows) {
            Allocation allocation = item.exclusive()
                    ? findExclusive(nodes, tenantOf(item.id()), item.requiredMb())
                    : find(nodes, reserved, item.requiredMb());
            if (allocation == null) {
                continue;
            }
            OffsetDateTime expiresAt = now.plusSeconds(item.ttlSeconds());
            int updated = jdbc.update("""
                    UPDATE gpu_lease
                    SET state='RESERVED', node_id=?, device_index=?, expires_at=?,
                        heartbeat_at=?, updated_at=?, reason='promoted from queue'
                    WHERE id=? AND state='QUEUED' AND expires_at > now()
                    """, allocation.nodeId(), allocation.deviceIndex(), expiresAt, now, now, item.id());
            if (updated > 0) {
                reserved.merge(key(allocation.nodeId(), allocation.deviceIndex()),
                        item.requiredMb(), Long::sum);
                count("promote", "promoted");
                long waitedMs = item.queuedAt() == null ? 0
                        : Math.max(0, Duration.between(item.queuedAt(), now).toMillis());
                recordLeaseEvent(tenantOf(item.id()), "promoted", item.id(), item.taskId(),
                        item.taskId(), item.workerId(), allocation.nodeId(),
                        allocation.deviceIndex(), "system", "promoted from queue",
                        Map.of("requiredMb", item.requiredMb(), "queueWaitMs", waitedMs));
                recordLeaseEvent(tenantOf(item.id()), "reserved", item.id(), item.taskId(),
                        item.taskId(), item.workerId(), allocation.nodeId(),
                        allocation.deviceIndex(), "system", "reserved after promotion",
                        Map.of("requiredMb", item.requiredMb(),
                                "freeMb", allocation.freeMb()));
                log.info("[GPU LEASE] promoted leaseId={} taskId={} workerId={} nodeId={} "
                                + "deviceIndex={} requiredMb={} priority={} queueWaitMs={}",
                        item.id(), item.taskId(), item.workerId(), allocation.nodeId(),
                        allocation.deviceIndex(), item.requiredMb(),
                        effectivePriority(item, now), waitedMs);
            }
        }
    }

    /** 过期租约回收，并尝试晋升队列。 */
    @Scheduled(fixedDelayString = "${maas.gpu.governor.reap-interval-ms:15000}")
    public synchronized void reapExpired() {
        List<GpuLeaseResponse> queuedTimeouts = jdbc.query("""
                SELECT * FROM gpu_lease WHERE state='QUEUED' AND expires_at <= now()
                """, (rs, rowNum) -> map(rs));
        int updated = jdbc.update("""
                UPDATE gpu_lease
                SET state='EXPIRED', updated_at=?, released_at=?, reason='lease expired'
                WHERE state IN ('RESERVED','RUNNING','QUEUED') AND expires_at <= now()
                """, OffsetDateTime.now(), OffsetDateTime.now());
        if (updated > 0) {
            count("lease", "expired");
            log.info("[GPU LEASE] expired count={} reason=ttl", updated);
        }
        for (GpuLeaseResponse lease : queuedTimeouts) {
            count("lease", "queue_timeout");
            long waitedMs = lease.queuedAt() == null ? 0
                    : Math.max(0, Duration.between(lease.queuedAt(),
                            OffsetDateTime.now()).toMillis());
            recordLeaseEvent(tenantOf(lease.id()), "lease_timeout", lease.id(),
                    lease.taskId(), lease.taskId(), lease.workerId(), null, null,
                    "system", "queue wait exhausted", Map.of("queueWaitMs", waitedMs));
            log.warn("[GPU LEASE] queue timeout leaseId={} taskId={} waitedMs={}",
                    lease.id(), lease.taskId(), waitedMs);
        }
        // 驱逐由 promoteQueued 定时器在锁外处理，这里只做无外部调用的队列晋升。
        promoteQueuedLocked();
    }

    /**
     * 释放对账：显存实际下降后确认 RELEASED，超时则标记 ORPHANED。
     */
    @Scheduled(fixedDelayString = "${maas.gpu.release.verify-interval-ms:5000}")
    public synchronized void verifyReleases() {
        List<GpuLeaseResponse> rows = jdbc.query("""
                SELECT * FROM gpu_lease WHERE state='RELEASING'
                """, (rs, rowNum) -> map(rs));
        if (rows.isEmpty()) {
            return;
        }
        List<GpuResponses.NodeView> nodes = query.nodes();
        OffsetDateTime now = OffsetDateTime.now();
        for (GpuLeaseResponse lease : rows) {
            verifyRelease(lease, nodes, now);
        }
    }

    /** 心跳失联回收：scheduler 启动宽限期后仍未续租的活跃租约标记为孤儿。 */
    @Scheduled(fixedDelayString = "${maas.gpu.lease.stale-check-interval-ms:30000}")
    public synchronized void reapStaleHeartbeats() {
        OffsetDateTime now = OffsetDateTime.now();
        if (now.isBefore(startedAt.plusNanos(heartbeatStaleMs * 1_000_000L))) {
            return;
        }
        int updated = jdbc.update("""
                UPDATE gpu_lease
                SET state='ORPHANED', orphaned_at=?, last_verified_at=?, updated_at=?,
                    reason='lease heartbeat stale'
                WHERE state IN ('RESERVED','RUNNING') AND expires_at > now()
                  AND heartbeat_at < now() - (? * interval '1 millisecond')
                """, now, now, now, heartbeatStaleMs);
        if (updated > 0) {
            log.warn("[GPU LEASE] orphaned staleHeartbeat count={} thresholdMs={}",
                    updated, heartbeatStaleMs);
        }
    }

    /** 对账单条释放租约。 */
    private void verifyRelease(GpuLeaseResponse lease, List<GpuResponses.NodeView> nodes,
                               OffsetDateTime now) {
        Long used = deviceUsedMb(nodes, lease.nodeId(), lease.deviceIndex());
        long targetMb = releaseTargetMb(lease);
        boolean dropped = lease.releaseBaselineMb() != null && used != null
                && lease.releaseBaselineMb() - used >= targetMb;
        if (dropped) {
            markReleased(lease, now, lease.releaseBaselineMb() - used);
            return;
        }
        long orphanAfterMs = orphanAfterMs(lease.runtimeType());
        boolean timedOut = lease.releaseRequestedAt() != null
                && now.isAfter(lease.releaseRequestedAt().plusNanos(orphanAfterMs * 1_000_000L));
        if (timedOut) {
            markOrphaned(lease, now);
            return;
        }
        jdbc.update("""
                UPDATE gpu_lease SET last_verified_at=?, updated_at=?
                WHERE id=? AND state='RELEASING'
                """, now, now, lease.id());
    }

    /** 标记释放已确认，并记录 observedMb 与实际释放量偏差。 */
    private void markReleased(GpuLeaseResponse lease, OffsetDateTime now, long actualDropMb) {
        int updated = jdbc.update("""
                UPDATE gpu_lease
                SET state='RELEASED', released_at=?, last_verified_at=?, updated_at=?
                WHERE id=? AND state='RELEASING'
                """, now, now, now, lease.id());
        if (updated == 0) {
            return;
        }
        count("release", "released");
        recordLeaseEvent(tenantOf(lease.id()), "released", lease.id(), lease.taskId(),
                lease.taskId(), lease.workerId(), lease.nodeId(), lease.deviceIndex(),
                "system", "release verified",
                Map.of("actualDropMb", actualDropMb,
                        "observedMb", lease.observedMb() == null ? 0 : lease.observedMb()));
        log.info("[GPU LEASE] released leaseId={} verified=true actualDropMb={}",
                lease.id(), actualDropMb);
        Long observed = lease.observedMb();
        if (observed == null) {
            return;
        }
        long delta = Math.abs(observed - actualDropMb);
        long tolerance = Math.max(observedMismatchMb, Math.abs(observed) / 5);
        if (delta <= tolerance) {
            return;
        }
        try {
            String detail = JSON.writeValueAsString(java.util.Map.of(
                    "observedMb", observed, "actualDropMb", actualDropMb,
                    "deltaMb", delta, "taskId", lease.taskId()));
            jdbc.update("""
                    INSERT INTO gpu_event (id, tenant_id, type, node_id, device_index,
                                           actor, reason, detail_json, created_at)
                    VALUES (?, ?, 'observed_mismatch', ?, ?, 'system', ?, ?::jsonb, now())
                    """, IdWorker.getId(), tenantOf(lease.id()), lease.nodeId(), lease.deviceIndex(),
                    "observedMb differs from actual release", detail);
            log.warn("[GPU LEASE] observed mismatch leaseId={} observedMb={} actualDropMb={} deltaMb={}",
                    lease.id(), observed, actualDropMb, delta);
        } catch (Exception ex) {  // noqa: BLE001 - 观测事件失败不影响释放确认
            log.warn("[GPU LEASE] observed mismatch event failed leaseId={}: {}",
                    lease.id(), ex.getMessage());
        }
    }

    /** 读取租约租户。 */
    private long tenantOf(long leaseId) {
        Long tenantId = jdbc.queryForObject("SELECT tenant_id FROM gpu_lease WHERE id=?",
                Long.class, leaseId);
        return tenantId == null ? 0L : tenantId;
    }

    /** 标记释放超时为孤儿。 */
    private void markOrphaned(GpuLeaseResponse lease, OffsetDateTime now) {
        int updated = jdbc.update("""
                UPDATE gpu_lease
                SET state='ORPHANED', orphaned_at=?, last_verified_at=?, updated_at=?
                WHERE id=? AND state='RELEASING'
                """, now, now, now, lease.id());
        if (updated > 0) {
            count("release", "orphaned");
            recordLeaseEvent(tenantOf(lease.id()), "orphaned", lease.id(), lease.taskId(),
                    lease.taskId(), lease.workerId(), lease.nodeId(), lease.deviceIndex(),
                    "system", "release not observed", Map.of());
            log.warn("[GPU LEASE] orphaned leaseId={} reason=release not observed", lease.id());
        }
    }

    private GpuLeaseResponse insertReserved(long tenantId, GpuLeaseRequest request,
                                            Allocation allocation, boolean preauthorized,
                                            boolean breakGlassLease, int ttlSeconds) {
        OffsetDateTime now = OffsetDateTime.now();
        GpuLeaseResponse lease = new GpuLeaseResponse(
                IdWorker.getId(), request.taskId(), request.workerId(), request.runtimeType(),
                allocation.nodeId(), allocation.deviceIndex(), request.requiredMb(),
                request.priority(), "RESERVED", UUID.randomUUID().toString(),
                now.plusSeconds(ttlSeconds), now, null, 0, ttlSeconds,
                leaseType(request.leaseType()), request.exclusive(), null, null, null, null, null, null, null, now,
                null);
        jdbc.update("""
                INSERT INTO gpu_lease
                  (id, tenant_id, task_id, worker_id, runtime_type, node_id, device_index,
                   required_mb, priority, state, fencing_token, expires_at, heartbeat_at,
                   ttl_seconds, lease_type, exclusive, break_glass, created_at, updated_at)
                VALUES (?, ?, ?, ?, ?, ?, ?, ?, ?, 'RESERVED', ?, ?, ?, ?, ?, ?, ?, ?, ?)
                """, lease.id(), tenantId, lease.taskId(), lease.workerId(), lease.runtimeType(),
                lease.nodeId(), lease.deviceIndex(), lease.requiredMb(), lease.priority(),
                lease.fencingToken(), lease.expiresAt(), lease.heartbeatAt(),
                lease.ttlSeconds(), lease.leaseType(), request.exclusive(), breakGlassLease, now, now);
        recordLeaseEvent(tenantId, "reserved", lease.id(), lease.taskId(), lease.taskId(),
                lease.workerId(), lease.nodeId(), lease.deviceIndex(), "system", "reserved",
                Map.of("requiredMb", lease.requiredMb(), "freeMb", allocation.freeMb(),
                        "leaseType", lease.leaseType(), "breakGlass", breakGlassLease));
        log.info("[GPU LEASE] acquired leaseId={} taskId={} workerId={} nodeId={} "
                        + "deviceIndex={} requiredMb={} priority={} type={} preauth={} "
                        + "breakGlass={} freeMb={}",
                lease.id(), lease.taskId(), lease.workerId(), lease.nodeId(),
                lease.deviceIndex(), lease.requiredMb(), lease.priority(), lease.leaseType(),
                preauthorized, breakGlassLease, allocation.freeMb());
        return lease;
    }

    private GpuLeaseResponse insertQueued(long tenantId, GpuLeaseRequest request,
                                          boolean preauthorized, int ttlSeconds) {
        OffsetDateTime now = OffsetDateTime.now();
        GpuLeaseResponse lease = new GpuLeaseResponse(
                IdWorker.getId(), request.taskId(), request.workerId(), request.runtimeType(),
                "", 0, request.requiredMb(), request.priority(), "QUEUED",
                UUID.randomUUID().toString(), now.plusNanos(request.maxWaitMs() * 1_000_000),
                now, now, request.maxWaitMs(), ttlSeconds,
                leaseType(request.leaseType()), request.exclusive(), null, null, null, null, null, null, null, now,
                null);
        jdbc.update("""
                INSERT INTO gpu_lease
                  (id, tenant_id, task_id, worker_id, runtime_type, node_id, device_index,
                   required_mb, priority, state, fencing_token, expires_at, heartbeat_at,
                   max_wait_ms, ttl_seconds, lease_type, exclusive, queued_at, created_at, updated_at)
                VALUES (?, ?, ?, ?, ?, '', 0, ?, ?, 'QUEUED', ?, ?, ?, ?, ?, ?, ?, ?, ?, ?)
                """, lease.id(), tenantId, lease.taskId(), lease.workerId(), lease.runtimeType(),
                lease.requiredMb(), lease.priority(), lease.fencingToken(), lease.expiresAt(),
                lease.heartbeatAt(), lease.maxWaitMs(), lease.ttlSeconds(), lease.leaseType(),
                request.exclusive(), now, now, now);
        recordLeaseEvent(tenantId, "queued", lease.id(), lease.taskId(), lease.taskId(),
                lease.workerId(), null, null, "system", "queued",
                Map.of("requiredMb", lease.requiredMb(), "priority", lease.priority(),
                        "leaseType", lease.leaseType()));
        log.info("[GPU LEASE] queued leaseId={} taskId={} workerId={} requiredMb={} "
                        + "priority={} type={} preauth={} maxWaitMs={}",
                lease.id(), lease.taskId(), lease.workerId(), lease.requiredMb(),
                lease.priority(), lease.leaseType(), preauthorized, lease.maxWaitMs());
        return lease;
    }

    /** 独占租约：只选择当前没有任何活跃租约、且显存足够的设备。 */
    private Allocation findExclusive(List<GpuResponses.NodeView> nodes, long tenantId,
                                     long requiredMb) {
        Set<String> busy = busyDevices(tenantId);
        Allocation best = null;
        for (GpuResponses.NodeView node : nodes) {
            for (GpuResponses.DeviceView device : node.gpus()) {
                if ("offline".equalsIgnoreCase(device.state())) {
                    continue;
                }
                String key = key(node.nodeId(), device.deviceIndex());
                if (busy.contains(key)) {
                    continue;
                }
                long freeMb = device.vramFreeBytes() / MIB;
                if (freeMb >= requiredMb + Math.max(0, headroomMb)
                        && (best == null || freeMb > best.freeMb())) {
                    best = new Allocation(node.nodeId(), device.deviceIndex(), freeMb);
                }
            }
        }
        return best;
    }

    /** 当前存在活跃租约的设备集合（含 RESERVED/RUNNING/RELEASING）。 */
    private Set<String> busyDevices(long tenantId) {
        return Set.copyOf(jdbc.query("""
                SELECT DISTINCT node_id, device_index
                FROM gpu_lease
                WHERE tenant_id=? AND state IN ('RESERVED','RUNNING','RELEASING')
                  AND lease_type <> 'WORKER_BASE' AND expires_at > now()
                """, (rs, rowNum) -> key(rs.getString("node_id"), rs.getInt("device_index")),
                tenantId));
    }

    private Allocation find(List<GpuResponses.NodeView> nodes, java.util.Map<String, Long> reserved,
                            long requiredMb) {
        return find(nodes, reserved, requiredMb, headroomMb);
    }

    private Allocation find(List<GpuResponses.NodeView> nodes, java.util.Map<String, Long> reserved,
                            long requiredMb, long extraHeadroomMb) {
        Allocation best = null;
        for (GpuResponses.NodeView node : nodes) {
            for (GpuResponses.DeviceView device : node.gpus()) {
                if ("offline".equalsIgnoreCase(device.state())) {
                    continue;
                }
                long reservedMb = reserved.getOrDefault(key(node.nodeId(), device.deviceIndex()), 0L);
                long freeMb = device.vramFreeBytes() / MIB - reservedMb;
                if (freeMb >= requiredMb + Math.max(0, extraHeadroomMb)
                        && (best == null || freeMb > best.freeMb())) {
                    best = new Allocation(node.nodeId(), device.deviceIndex(), freeMb);
                }
            }
        }
        return best;
    }

    /**
     * 按任务 ID 查询活跃租约，供客户端超时后对账。
     *
     * @param tenantId 租户
     * @param taskId 任务 ID
     * @return 活跃租约，不存在返回 null
     */
    public GpuLeaseResponse activeByTask(long tenantId, String taskId) {
        List<GpuLeaseResponse> rows = jdbc.query("""
                SELECT * FROM gpu_lease
                WHERE tenant_id=? AND task_id=? AND state IN ('QUEUED','RESERVED','RUNNING','RELEASING')
                  AND expires_at > now()
                LIMIT 1
                """, (rs, rowNum) -> map(rs), tenantId, taskId);
        return rows.isEmpty() ? null : rows.get(0);
    }

    private List<GpuLeaseResponse> activeLeases(long tenantId) {
        return leasesByState(tenantId, "RESERVED", 200);
    }

    private List<GpuLeaseResponse> releasingLeases(long tenantId) {
        return leasesByState(tenantId, "RELEASING", 200);
    }

    private List<GpuLeaseResponse> orphanedLeases(long tenantId) {
        return leasesByState(tenantId, "ORPHANED", 100);
    }

    private List<GpuLeaseResponse> leasesByState(long tenantId, String state, int limit) {
        return jdbc.query("""
                SELECT * FROM gpu_lease
                WHERE tenant_id=? AND state=?
                ORDER BY created_at DESC LIMIT ?
                """, (rs, rowNum) -> map(rs), tenantId, state, limit);
    }

    private List<GpuLeaseResponse> queuedLeases(long tenantId) {
        return jdbc.query("""
                SELECT * FROM gpu_lease
                WHERE state='QUEUED' AND expires_at > now()
                  AND (? = 0 OR tenant_id=?)
                ORDER BY queued_at, created_at
                """, (rs, rowNum) -> map(rs), tenantId, tenantId);
    }

    private int queuedCount(long tenantId) {
        Integer count = jdbc.queryForObject("""
                SELECT count(*) FROM gpu_lease
                WHERE tenant_id=? AND state='QUEUED' AND expires_at > now()
                """, Integer.class, tenantId);
        return count == null ? 0 : count;
    }

    private java.util.Map<String, Long> reservedByDeviceAll(List<GpuResponses.NodeView> nodes) {
        var running = runningSignals(nodes);
        var result = new java.util.HashMap<String, Long>();
        jdbc.query("""
                SELECT node_id, device_index, task_id, runtime_type, required_mb
                FROM gpu_lease
                WHERE state IN ('RESERVED','RUNNING') AND expires_at > now()
                """, rs -> {
            String key = key(rs.getString("node_id"), rs.getInt("device_index"));
            if (!coveredByRunning(running, key, rs.getString("task_id"),
                    rs.getString("runtime_type"))) {
                result.merge(key, rs.getLong("required_mb"), Long::sum);
            }
        });
        return result;
    }

    /**
     * 收集当前真正占用 GPU 的容器信号。
     *
     * <p>node-agent 上报的 container.taskId 是 componentId（如
     * {@code platform:imagegen-worker}），而租约 taskId 是业务任务 ID
     * （如 {@code imagegen:...}）。因此不能只做 taskId 精确匹配；这里同时收集
     * 容器名/组件 ID/运行时类型，用 runtimeType 包含关系识别已加载租约。</p>
     */
    private java.util.Map<String, java.util.Set<String>> runningSignals(
            List<GpuResponses.NodeView> nodes) {
        var running = new java.util.HashMap<String, java.util.Set<String>>();
        for (GpuResponses.NodeView node : nodes) {
            for (GpuResponses.DeviceView device : node.gpus()) {
                var signals = new java.util.HashSet<String>();
                for (GpuResponses.ContainerView container : device.containers()) {
                    if (container.pids() == null || container.pids().isEmpty()) {
                        continue;
                    }
                    addSignal(signals, container.name());
                    addSignal(signals, container.componentId());
                    addSignal(signals, container.taskId());
                    addSignal(signals, container.runtimeType());
                }
                running.put(key(node.nodeId(), device.deviceIndex()), signals);
            }
        }
        return running;
    }

    /** 添加小写容器信号，忽略空值。 */
    private static void addSignal(java.util.Set<String> signals, String value) {
        if (value != null && !value.isBlank()) {
            signals.add(value.toLowerCase(java.util.Locale.ROOT));
        }
    }

    /** 租约是否已被正在占用 GPU 的容器覆盖，避免重复扣减已计入 free 的显存。 */
    private static boolean coveredByRunning(
            java.util.Map<String, java.util.Set<String>> running, String key,
            String taskId, String runtimeType) {
        var signals = running.getOrDefault(key, java.util.Set.of());
        if (taskId != null && signals.contains(taskId.toLowerCase(java.util.Locale.ROOT))) {
            return true;
        }
        if (runtimeType == null || runtimeType.isBlank()) {
            return false;
        }
        String runtime = runtimeType.toLowerCase(java.util.Locale.ROOT);
        for (String signal : signals) {
            if (signal.contains(runtime)) {
                return true;
            }
        }
        return false;
    }

    private java.util.Map<String, Long> reservedByDevice(long tenantId,
                                                         List<GpuResponses.NodeView> nodes) {
        var running = runningSignals(nodes);
        var result = new java.util.HashMap<String, Long>();
        jdbc.query("""
                SELECT node_id, device_index, task_id, runtime_type, required_mb
                FROM gpu_lease
                WHERE tenant_id=? AND state IN ('RESERVED','RUNNING') AND expires_at > now()
                """, rs -> {
            String key = key(rs.getString("node_id"), rs.getInt("device_index"));
            // 已加载租约的显存已体现在 vramFreeBytes 中，不再重复扣减。
            if (!coveredByRunning(running, key, rs.getString("task_id"),
                    rs.getString("runtime_type"))) {
                result.merge(key, rs.getLong("required_mb"), Long::sum);
            }
        }, tenantId);
        return result;
    }

    /** 匹配关键 worker 的静态预授权。 */
    private Reservation reservation(long tenantId, String runtimeType) {
        List<Reservation> rows = jdbc.query("""
                SELECT reserved_mb, ttl_seconds FROM gpu_reservation
                WHERE tenant_id=? AND runtime_type=? AND enabled=TRUE
                """, (rs, i) -> new Reservation(rs.getLong("reserved_mb"),
                        rs.getInt("ttl_seconds")), tenantId, runtimeType);
        return rows.isEmpty() ? null : rows.get(0);
    }

    /** 预授权 TTL 取请求与静态预留的较大值。 */
    private int effectiveTtl(GpuLeaseRequest request, Reservation reservation) {
        if (reservation == null) {
            return request.ttlSeconds();
        }
        if (request.requiredMb() > reservation.reservedMb()) {
            throw new BizException(ErrorCode.INVALID_PARAM,
                    "请求显存超过预授权额度 " + reservation.reservedMb() + " MiB");
        }
        return Math.max(request.ttlSeconds(), reservation.ttlSeconds());
    }

    /** break-glass 是否允许本次请求进入静态预算；仍要求实际 free。 */
    private boolean allowBreakGlass(long tenantId, GpuLeaseRequest request) {
        GpuResponses.BreakGlassView window = breakGlass.active(tenantId);
        if (window == null) {
            return false;
        }
        return usedBreakGlassMb(tenantId) + request.requiredMb() <= window.budgetMb();
    }

    private long usedBreakGlassMb(long tenantId) {
        Long used = jdbc.queryForObject("""
                SELECT COALESCE(sum(required_mb), 0) FROM gpu_lease
                WHERE tenant_id=? AND break_glass=TRUE
                  AND state IN ('RESERVED','RUNNING') AND expires_at > now()
                """, Long.class, tenantId);
        return used == null ? 0 : used;
    }

    private void pauseForInventory() {
        try {
            Thread.sleep(500);
        } catch (InterruptedException ex) {
            Thread.currentThread().interrupt();
        }
    }

    private long effectivePriority(GpuLeaseResponse lease, OffsetDateTime now) {
        if (lease.queuedAt() == null) {
            return lease.priority();
        }
        long waited = Math.max(0, Duration.between(lease.queuedAt(), now).toMillis());
        return lease.priority() + waited / agingStepMs;
    }

    private Long deviceUsedMb(String nodeId, int deviceIndex) {
        return deviceUsedMb(query.nodes(), nodeId, deviceIndex);
    }

    private Long deviceUsedMb(List<GpuResponses.NodeView> nodes, String nodeId, int deviceIndex) {
        for (GpuResponses.NodeView node : nodes) {
            if (!node.nodeId().equals(nodeId)) {
                continue;
            }
            for (GpuResponses.DeviceView device : node.gpus()) {
                if (device.deviceIndex() == deviceIndex && device.vramUsedBytes() != null) {
                    return device.vramUsedBytes() / MIB;
                }
            }
        }
        return null;
    }

    private long releaseTargetMb(GpuLeaseResponse lease) {
        long target = lease.observedMb() != null && lease.observedMb() > 0
                ? lease.observedMb() : releaseDropThresholdMb;
        if (lease.releaseBaselineMb() != null && lease.releaseBaselineMb() > 0) {
            // observed 与基线矛盾时不可信，回退到最小实际下降阈值。
            target = target > lease.releaseBaselineMb()
                    ? releaseDropThresholdMb : Math.min(target, lease.releaseBaselineMb());
        }
        // 设备采样/观测值有 MiB 级舍入与并发噪声，允许 drop-threshold 误差。
        return Math.max(1, target - releaseDropThresholdMb);
    }

    private long orphanAfterMs(String runtimeType) {
        String type = runtimeType == null ? "" : runtimeType.toLowerCase();
        if (type.contains("imagegen")) {
            return imagegenOrphanMs;
        }
        if (type.contains("translation")) {
            return translationOrphanMs;
        }
        return defaultOrphanMs;
    }

    /** 写入租约生命周期事件；失败不影响租约主流程。 */
    private void recordLeaseEvent(long tenantId, String phase, Long leaseId,
                                  String correlationId, String taskId, String workerId,
                                  String nodeId, Integer deviceIndex, String actor,
                                  String reason, Map<String, Object> detail) {
        try {
            events.recordLease(tenantId, phase, leaseId, correlationId, taskId, workerId,
                    nodeId, deviceIndex, actor, reason, detail);
        } catch (Exception ex) {  // noqa: BLE001 - 事件失败不阻断租约
            log.warn("[GPU LEASE EVENT] write failed phase={} leaseId={}: {}",
                    phase, leaseId, ex.getMessage());
        }
    }

    /** 读取任务 ID。 */
    private String taskIdOf(long id) {
        return jdbc.queryForObject("SELECT task_id FROM gpu_lease WHERE id=?", String.class, id);
    }

    /** 读取 worker ID。 */
    private String workerIdOf(long id) {
        return jdbc.queryForObject("SELECT worker_id FROM gpu_lease WHERE id=?", String.class, id);
    }

    private ReleaseTarget releaseTarget(long id, String fencingToken) {
        List<ReleaseTarget> rows = jdbc.query("""
                SELECT tenant_id, task_id, worker_id, runtime_type, state, node_id,
                       device_index, release_baseline_mb
                FROM gpu_lease WHERE id=? AND fencing_token=?
                """, (rs, rowNum) -> new ReleaseTarget(
                        rs.getLong("tenant_id"), rs.getString("task_id"),
                        rs.getString("worker_id"), rs.getString("runtime_type"),
                        rs.getString("state"), rs.getString("node_id"),
                        rs.getInt("device_index"), nullableLong(rs, "release_baseline_mb")),
                id, fencingToken);
        return rows.isEmpty() ? null : rows.get(0);
    }

    private static Long nullableLong(ResultSet rs, String column) throws SQLException {
        long value = rs.getLong(column);
        return rs.wasNull() ? null : value;
    }

    private static String leaseType(String value) {
        String normalized = value == null ? "" : value.trim().toUpperCase();
        return "RESIDENCY".equals(normalized) || "WORKER_BASE".equals(normalized)
                ? normalized : "TASK";
    }

    private static String key(String nodeId, int deviceIndex) {
        return nodeId + "#" + deviceIndex;
    }

    private static GpuLeaseResponse map(ResultSet rs) throws SQLException {
        return new GpuLeaseResponse(
                rs.getLong("id"), rs.getString("task_id"), rs.getString("worker_id"),
                rs.getString("runtime_type"), rs.getString("node_id"), rs.getInt("device_index"),
                rs.getLong("required_mb"), rs.getInt("priority"), rs.getString("state"),
                rs.getString("fencing_token"), rs.getObject("expires_at", OffsetDateTime.class),
                rs.getObject("heartbeat_at", OffsetDateTime.class),
                rs.getObject("queued_at", OffsetDateTime.class), rs.getLong("max_wait_ms"),
                rs.getInt("ttl_seconds"), rs.getString("lease_type"), rs.getBoolean("exclusive"),
                nullableLong(rs, "observed_mb"), nullableLong(rs, "release_baseline_mb"),
                rs.getObject("release_requested_at", OffsetDateTime.class),
                rs.getObject("last_verified_at", OffsetDateTime.class),
                rs.getObject("orphaned_at", OffsetDateTime.class),
                nullableLong(rs, "owner_pid"), rs.getString("container_id"),
                rs.getObject("created_at", OffsetDateTime.class),
                rs.getObject("released_at", OffsetDateTime.class));
    }

    private record Allocation(String nodeId, int deviceIndex, long freeMb) {
    }

    private record Reservation(long reservedMb, int ttlSeconds) {
    }

    private record ReleaseTarget(long tenantId, String taskId, String workerId,
                                 String runtimeType, String state, String nodeId,
                                 int deviceIndex, Long baselineMb) {
    }
}
