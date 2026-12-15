/*
 * AI-MaaS - AI Model as a Service Platform
 * Copyright (c) 2026 清如许 <solomonxu@163.com>
 * SPDX-License-Identifier: Apache-2.0
 */

package com.maas.scheduler.app.service;

import com.fasterxml.jackson.core.JsonProcessingException;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.maas.common.core.tenant.TenantContext;
import com.maas.common.runtime.ws.WsPayloads;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.sql.Connection;
import java.sql.PreparedStatement;
import java.sql.Array;
import java.sql.SQLException;
import java.sql.Types;
import java.time.OffsetDateTime;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;

/**
 * GPU 上报摄入服务（M1-⑤）：GPU_REGISTER/GPU_REPORT/NODE_STATUS.tasks → 落库。
 *
 * <p>分层：app。upsert gpu.gpu_device 指标；按任务 upsert gpu.gpu_allocation 并记录 alloc/release 事件。</p>
 */
@Service
public class GpuIngestService {

    private static final Logger log = LoggerFactory.getLogger(GpuIngestService.class);
    private static final ObjectMapper JSON = new ObjectMapper();

    private final JdbcTemplate jdbc;
    private final GpuPolicyService policyService;

    public GpuIngestService(JdbcTemplate jdbc, GpuPolicyService policyService) {
        this.jdbc = jdbc;
        this.policyService = policyService;
    }

    /**
     * 处理 GPU_REGISTER：注册节点与卡静态信息。
     *
     * @param nodeId   节点 ID
     * @param payload  GPU_REGISTER payload
     */
    @Transactional
    public void onRegister(String nodeId, WsPayloads.GpuRegister payload) {
        long tenantId = TenantContext.getTenantId();
        for (WsPayloads.GpuDeviceInfo gpu : payload.gpus()) {
            jdbc.update(con -> {
                PreparedStatement ps = con.prepareStatement(
                        "INSERT INTO gpu.gpu_device (id, tenant_id, node_id, device_index, vendor, arch,"
                                + " vram_total_bytes, vram_used_bytes, vram_free_bytes, rocm_version,"
                                + " hostname, ip_address, state, last_seen_at, created_at, updated_at, version)"
                                + " VALUES (?, ?, ?, ?, ?, ?, ?, 0, ?, ?, ?, ?, 'active', now(), now(), now(), 0)"
                                + " ON CONFLICT (node_id, device_index) DO UPDATE SET"
                                + " vendor=EXCLUDED.vendor, arch=EXCLUDED.arch,"
                                + " vram_total_bytes=EXCLUDED.vram_total_bytes,"
                                + " rocm_version=EXCLUDED.rocm_version,"
                                + " hostname=COALESCE(EXCLUDED.hostname, gpu.gpu_device.hostname),"
                                + " ip_address=COALESCE(EXCLUDED.ip_address, gpu.gpu_device.ip_address),"
                                + " last_seen_at=now(), updated_at=now()");
                ps.setLong(1, _snowflake());
                ps.setLong(2, tenantId);
                ps.setString(3, nodeId);
                ps.setInt(4, gpu.deviceIndex());
                ps.setString(5, gpu.vendor());
                ps.setString(6, gpu.arch());
                ps.setLong(7, nz(gpu.vramTotalBytes()));
                ps.setLong(8, nz(gpu.vramTotalBytes()));
                ps.setString(9, payload.rocmVersion());
                ps.setString(10, payload.hostname());
                ps.setString(11, payload.ipAddress());
                return ps;
            });
        }
        log.info("[GPU INGEST] register nodeId={} gpus={}", nodeId, payload.gpus().size());
    }

    /**
     * 处理 GPU_REPORT：更新卡指标并 upsert 容器/任务占用。
     *
     * <p>卡记录缺失时自动创建（vendor 未知填 unknown），保证仅上报 GPU_REPORT
     * （未先 GPU_REGISTER）的节点/卡也能被发现。</p>
     *
     * @param nodeId  节点 ID
     * @param payload GPU_REPORT payload
     */
    @Transactional
    public void onReport(String nodeId, WsPayloads.GpuReport payload) {
        long tenantId = TenantContext.getTenantId();
        for (WsPayloads.GpuDeviceReport gpu : payload.gpus()) {
            NormalizedContainers normalized = normalizeContainers(gpu.containers());
            upsertDeviceFromReport(tenantId, nodeId, payload.hostname(), payload.ipAddress(),
                    gpu, normalized);
            if (gpu.containers() != null) {
                for (WsPayloads.GpuContainerUsage c : gpu.containers()) {
                    if (c.taskId() != null && c.runtimeType() != null) {
                        upsertAllocation(tenantId, c.runtimeType(), c.taskId(), nodeId,
                                new int[]{gpu.deviceIndex()}, c.name(), null,
                                nz(c.vramUsedBytes()), null,
                                onlyActivePids(c.pids(), normalized.pids()));
                    }
                }
            }
        }
    }

    /** 按 GPU_REPORT 更新卡指标；不存在则自动创建（state 默认 active）。 */
    private void upsertDeviceFromReport(long tenantId, String nodeId, String hostname,
                                        String ipAddress, WsPayloads.GpuDeviceReport gpu,
                                        NormalizedContainers normalized) {
        List<Long> devicePids = normalized.pids();
        String containersJson = toJson(normalized.containers());
        long used = nz(gpu.vramUsedBytes());
        long free = nz(gpu.vramFreeBytes());
        long reportedTotal = nz(gpu.vramTotalBytes());
        final long total = reportedTotal > 0 ? reportedTotal : used + free;
        final String state = gpu.state() == null ? "active" : gpu.state();
        jdbc.update(con -> {
            PreparedStatement ps = con.prepareStatement(
                    "INSERT INTO gpu.gpu_device (id, tenant_id, node_id, device_index, vendor, arch,"
                            + " vram_total_bytes, vram_used_bytes, vram_free_bytes, util_percent,"
                            + " temp_c, power_w, hostname, ip_address, state, pids, containers_json,"
                            + " last_seen_at, created_at, updated_at, version)"
                            + " VALUES (?, ?, ?, ?, 'unknown', NULL, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?::jsonb, now(), now(), now(), 0)"
                            + " ON CONFLICT (node_id, device_index) DO UPDATE SET"
                            + " vram_total_bytes=CASE WHEN EXCLUDED.vram_total_bytes > 0"
                            + " THEN EXCLUDED.vram_total_bytes ELSE gpu.gpu_device.vram_total_bytes END,"
                            + " vram_used_bytes=EXCLUDED.vram_used_bytes,"
                            + " vram_free_bytes=EXCLUDED.vram_free_bytes,"
                            + " util_percent=EXCLUDED.util_percent, temp_c=EXCLUDED.temp_c,"
                            + " power_w=EXCLUDED.power_w, state=EXCLUDED.state, pids=EXCLUDED.pids,"
                            + " containers_json=EXCLUDED.containers_json,"
                            + " hostname=COALESCE(EXCLUDED.hostname, gpu.gpu_device.hostname),"
                            + " ip_address=COALESCE(EXCLUDED.ip_address, gpu.gpu_device.ip_address),"
                            + " last_seen_at=now(), updated_at=now()");
            ps.setLong(1, _snowflake());
            ps.setLong(2, tenantId);
            ps.setString(3, nodeId);
            ps.setInt(4, gpu.deviceIndex());
            ps.setLong(5, total);
            ps.setLong(6, used);
            ps.setLong(7, free);
            setNullableInt(ps, 8, gpu.utilPercent());
            setNullableInt(ps, 9, gpu.tempC());
            setNullableInt(ps, 10, gpu.powerW());
            ps.setString(11, hostname);
            ps.setString(12, ipAddress);
            ps.setString(13, state);
            ps.setArray(14, pidsArray(con, devicePids));
            ps.setString(15, containersJson);
            return ps;
        });

        // 历史时序（历史表缺失/异常不影响最新值写入）
        try {
            insertMetric(tenantId, nodeId, gpu, total, used);
        } catch (Exception ex) {  // noqa: BLE001
            log.warn("[GPU INGEST] metric insert failed node={} dev={}: {}", nodeId,
                    gpu.deviceIndex(), ex.getMessage());
        }
    }

    /** 写入 gpu_metric 历史（按天分区；同秒重复以 DO NOTHING 幂等）。 */
    private void insertMetric(long tenantId, String nodeId, WsPayloads.GpuDeviceReport gpu,
                              long total, long used) {
        Double memUtil = gpu.memoryUtilization() == null
                ? (total > 0 ? used * 100.0 / total : null) : gpu.memoryUtilization().doubleValue();
        jdbc.update("INSERT INTO gpu.gpu_metric (time, tenant_id, node_id, device_index, gpu_uuid,"
                        + " vram_used_bytes, memory_utilization, util_percent, temp_c, power_w,"
                        + " fan_speed_pct, pcie_link_gen, pcie_link_width, xid_error_count, health,"
                        + " quality, server_ts)"
                        + " VALUES (now(), ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, 'ok', now())"
                        + " ON CONFLICT (node_id, device_index, time) DO NOTHING",
                tenantId, nodeId, gpu.deviceIndex(), gpu.uuid(), used,
                memUtil, gpu.utilPercent(), gpu.tempC(), gpu.powerW(),
                gpu.fanSpeedPct(), gpu.pcieLinkGen(), gpu.pcieLinkWidth(), gpu.xidErrorCount(),
                gpu.health() == null ? "unknown" : gpu.health());
    }

    /**
     * 处理 NODE_STATUS.tasks：运行时自上报的任务占用；未上报的同类型任务置 released。
     *
     * @param nodeId      节点 ID
     * @param runtimeType 上报方运行时类型
     * @param tasks       任务占用列表
     */
    @Transactional
    public void onNodeStatus(String nodeId, String runtimeType, List<WsPayloads.GpuTaskUsage> tasks) {
        long tenantId = TenantContext.getTenantId();
        for (WsPayloads.GpuTaskUsage t : tasks) {
            upsertAllocation(tenantId, t.runtimeType() == null ? runtimeType : t.runtimeType(),
                    t.taskId(), nodeId, new int[]{t.gpuIndex() == null ? 0 : t.gpuIndex()},
                    null, null, nz(t.vramUsedBytes()), t.lastActiveAt(), null);
        }
        // 未出现在本节点同类型上报中的活跃分配 → released（可见性：推理空闲/训练结束）
        List<String> active = tasks.stream().map(WsPayloads.GpuTaskUsage::taskId).toList();
        StringBuilder sql = new StringBuilder(
                "SELECT id, last_active_at, device_indexes FROM gpu.gpu_allocation"
                        + " WHERE tenant_id=? AND node_id=? AND runtime_type=? AND status='running'");
        List<Object> params = new ArrayList<>(List.of(tenantId, nodeId, runtimeType));
        if (!active.isEmpty()) {
            sql.append(" AND task_id NOT IN (")
                    .append(String.join(",", active.stream().map(x -> "?").toList())).append(")");
            params.addAll(active);
        }
        List<StaleAlloc> stale = jdbc.query(sql.toString(), (rs, i) -> new StaleAlloc(
                rs.getLong("id"), rs.getObject("last_active_at", OffsetDateTime.class),
                intArray(rs)), params.toArray());

        // 依据策略判定释放原因：空闲超过 idle_ttl → timeout_unload，否则普通 release
        int idleTtl = policyService.effective("runtime", runtimeType).idleTtlSeconds();
        for (StaleAlloc row : stale) {
            boolean idle = idleTtl > 0 && row.lastActiveAt() != null
                    && java.time.Duration.between(row.lastActiveAt(), OffsetDateTime.now()).getSeconds()
                    >= idleTtl;
            String reason = idle ? "idle_ttl" : "not_reported";
            String eventType = idle ? "timeout_unload" : "release";
            jdbc.update("UPDATE gpu.gpu_allocation SET status='released', released_at=now(),"
                    + " updated_at=now(), reason=? WHERE id=?", reason, row.id());
            insertEvent(tenantId, eventType, row.id(), nodeId,
                    row.deviceIndexes().length > 0 ? row.deviceIndexes()[0] : null,
                    idle ? "auto" : "system", reason, null);
            updateDeviceStateUnloaded(tenantId, nodeId, row.deviceIndexes());
        }
    }

    /** upsert 活跃分配；新建或从 released 复活时记录 alloc 事件。 */
    private void upsertAllocation(long tenantId, String runtimeType, String taskId, String nodeId,
                                  int[] deviceIndexes, String container, Long requested,
                                  long used, String lastActiveAt, java.util.List<Long> pids) {
        String previous = jdbc.query(
                "SELECT status FROM gpu.gpu_allocation WHERE tenant_id=? AND runtime_type=? AND task_id=?",
                rs -> rs.next() ? rs.getString(1) : null, tenantId, runtimeType, taskId);
        int updated = jdbc.update(con -> {
            PreparedStatement ps = con.prepareStatement(
                    "UPDATE gpu.gpu_allocation SET vram_used_bytes=?, device_indexes=?, container_name=?,"
                            + " pids=?, last_active_at=?, idle_since=NULL, status='running', reason=NULL,"
                            + " released_at=NULL, updated_at=now()"
                            + " WHERE tenant_id=? AND runtime_type=? AND task_id=?");
            ps.setLong(1, used);
            ps.setArray(2, array(con, deviceIndexes));
            ps.setString(3, container);
            ps.setArray(4, pidsArray(con, pids));
            setTimestampOrNow(ps, 5, lastActiveAt);
            ps.setLong(6, tenantId);
            ps.setString(7, runtimeType);
            ps.setString(8, taskId);
            return ps;
        });
        if (updated > 0 && !"running".equals(previous)) {
            // 从 released 复活（如 cold 唤醒）→ 记录 alloc 事件
            insertEvent(tenantId, "alloc", findId(tenantId, runtimeType, taskId), nodeId,
                    deviceIndexes.length > 0 ? deviceIndexes[0] : null, "auto", "resumed", null);
        }
        if (updated == 0) {
            jdbc.update(con -> {
                PreparedStatement ps = con.prepareStatement(
                        "INSERT INTO gpu.gpu_allocation (id, tenant_id, runtime_type, task_id, node_id,"
                                + " device_indexes, container_name, pids, vram_requested_bytes, vram_used_bytes,"
                                + " priority, status, last_active_at, created_at, updated_at, version)"
                                + " VALUES (?, ?, ?, ?, ?, ?, ?, ?, ?, ?, 'DEFAULT', 'running', ?, now(), now(), 0)");
                ps.setLong(1, _snowflake());
                ps.setLong(2, tenantId);
                ps.setString(3, runtimeType);
                ps.setString(4, taskId);
                ps.setString(5, nodeId);
                ps.setArray(6, array(con, deviceIndexes));
                ps.setString(7, container);
                ps.setArray(8, pidsArray(con, pids));
                if (requested == null) {
                    ps.setNull(9, Types.BIGINT);
                } else {
                    ps.setLong(9, requested);
                }
                ps.setLong(10, used);
                setTimestampOrNow(ps, 11, lastActiveAt);
                return ps;
            });
            insertEvent(tenantId, "alloc", findId(tenantId, runtimeType, taskId), nodeId,
                    deviceIndexes.length > 0 ? deviceIndexes[0] : null, "auto", "task reported", null);
        }
        for (int index : deviceIndexes) {
            jdbc.update("UPDATE gpu.gpu_device SET state='active', updated_at=now()"
                    + " WHERE tenant_id=? AND node_id=? AND device_index=?", tenantId, nodeId, index);
        }
    }

    /**
     * 归一化容器快照：只保留 GPU 活跃 PID，并按容器聚合并去重。
     *
     * <p>node-agent 会同时上报 {@code gpu-processes} 汇总项和受管容器项。前者是
     * 驱动采集到的 GPU 活跃 PID，后者可能包含容器内普通进程；因此有汇总项时用
     * 其做交集，避免进程页展示 PID 1 或无关进程。旧版上报没有汇总项时保持兼容，
     * 将上报的容器 PID 视为 GPU 活跃 PID。</p>
     */
    private static NormalizedContainers normalizeContainers(List<WsPayloads.GpuContainerUsage> raw) {
        if (raw == null || raw.isEmpty()) {
            return new NormalizedContainers(List.of(), List.of());
        }
        boolean hasGpuMarker = false;
        Set<Long> gpuPids = new LinkedHashSet<>();
        for (WsPayloads.GpuContainerUsage c : raw) {
            if ("gpu-processes".equals(c.name())) {
                hasGpuMarker = true;
                addActivePids(gpuPids, c.pids());
            }
        }
        Set<Long> active = new LinkedHashSet<>();
        List<Map<String, Object>> containers = new ArrayList<>();
        for (WsPayloads.GpuContainerUsage c : raw) {
            if ("gpu-processes".equals(c.name())) {
                continue;
            }
            List<Long> pids = hasGpuMarker
                    ? onlyActivePids(c.pids(), List.copyOf(gpuPids))
                    : distinctActivePids(c.pids());
            if (pids.isEmpty()) {
                continue;
            }
            active.addAll(pids);
            containers.add(containerSnapshot(c.name(), c.name(), c.taskId(), c.runtimeType(),
                    c.vramUsedBytes(), pids));
        }
        if (hasGpuMarker) {
            Set<Long> remaining = new LinkedHashSet<>(gpuPids);
            remaining.removeAll(active);
            if (!remaining.isEmpty()) {
                active.addAll(remaining);
                containers.add(containerSnapshot("GPU 进程", null, null, null, null,
                        List.copyOf(remaining)));
            }
        }
        return new NormalizedContainers(containers, List.copyOf(active));
    }

    /** 只保留归一化后的 GPU 活跃 PID。 */
    private static List<Long> onlyActivePids(List<Long> pids, List<Long> active) {
        if (pids == null || pids.isEmpty()) {
            return List.of();
        }
        Set<Long> allowed = new LinkedHashSet<>(active);
        LinkedHashSet<Long> out = new LinkedHashSet<>();
        for (Long pid : pids) {
            if (pid != null && pid > 1 && allowed.contains(pid)) {
                out.add(pid);
            }
        }
        return List.copyOf(out);
    }

    /** 兼容旧上报：去重并过滤 PID 1。 */
    private static List<Long> distinctActivePids(List<Long> pids) {
        if (pids == null || pids.isEmpty()) {
            return List.of();
        }
        LinkedHashSet<Long> out = new LinkedHashSet<>();
        addActivePids(out, pids);
        return List.copyOf(out);
    }

    /** 加入有效 PID（非空且 >1）。 */
    private static void addActivePids(Set<Long> target, List<Long> pids) {
        if (pids == null) {
            return;
        }
        for (Long pid : pids) {
            if (pid != null && pid > 1) {
                target.add(pid);
            }
        }
    }

    /** 构造容器快照 JSON 行。 */
    private static Map<String, Object> containerSnapshot(String name, String componentId, String taskId,
                                                         String runtimeType, Long vramUsedBytes,
                                                         List<Long> pids) {
        Map<String, Object> row = new LinkedHashMap<>();
        row.put("name", name);
        row.put("componentId", componentId);
        row.put("taskId", taskId);
        row.put("runtimeType", runtimeType);
        row.put("vramUsedBytes", vramUsedBytes);
        row.put("pids", pids);
        return row;
    }

    /** 序列化快照；异常时降级为空数组，避免阻断指标入库。 */
    private static String toJson(Object value) {
        try {
            return JSON.writeValueAsString(value);
        } catch (JsonProcessingException ex) {
            log.warn("[GPU INGEST] container snapshot serialize failed: {}", ex.getMessage());
            return "[]";
        }
    }

    /** 归一化结果：快照 + GPU 活跃 PID。 */
    private record NormalizedContainers(List<Map<String, Object>> containers, List<Long> pids) {
    }

    /** Long 列表 → bigint[]（null=空数组）。 */
    private static Array pidsArray(Connection con, java.util.List<Long> pids) throws SQLException {
        long[] arr = pids == null ? new long[0] : pids.stream().filter(java.util.Objects::nonNull)
                .mapToLong(Long::longValue).toArray();
        return con.createArrayOf("bigint", java.util.Arrays.stream(arr).boxed().toArray());
    }

    /** 查询分配 ID。 */
    private Long findId(long tenantId, String runtimeType, String taskId) {
        return jdbc.queryForObject(
                "SELECT id FROM gpu.gpu_allocation WHERE tenant_id=? AND runtime_type=? AND task_id=?",
                Long.class, tenantId, runtimeType, taskId);
    }

    private void insertEvent(long tenantId, String type, Long allocationId, String nodeId,
                             Integer deviceIndex, String actor, String reason, String detail) {
        jdbc.update("INSERT INTO gpu.gpu_event (id, tenant_id, type, allocation_id, node_id, device_index,"
                        + " actor, reason, detail_json, created_at)"
                        + " VALUES (?, ?, ?, ?, ?, ?, ?, ?, ?::jsonb, now())",
                _snowflake(), tenantId, type, allocationId, nodeId, deviceIndex, actor, reason, detail);
    }

    /** 无剩余运行分配时把卡置为 unloaded。 */
    private void updateDeviceStateUnloaded(long tenantId, String nodeId, int[] deviceIndexes) {
        for (int index : deviceIndexes) {
            Integer running = jdbc.queryForObject(
                    "SELECT count(*) FROM gpu.gpu_allocation WHERE tenant_id=? AND node_id=?"
                            + " AND status='running' AND ? = ANY(device_indexes)",
                    Integer.class, tenantId, nodeId, index);
            if (running == null || running == 0) {
                jdbc.update("UPDATE gpu.gpu_device SET state='unloaded', updated_at=now()"
                        + " WHERE tenant_id=? AND node_id=? AND device_index=?", tenantId, nodeId, index);
            }
        }
    }

    private static int[] intArray(java.sql.ResultSet rs) throws java.sql.SQLException {
        java.sql.Array array = rs.getArray("device_indexes");
        if (array == null) {
            return new int[0];
        }
        Object raw = array.getArray();
        if (raw instanceof Integer[] ints) {
            int[] out = new int[ints.length];
            for (int i = 0; i < ints.length; i++) {
                out[i] = ints[i];
            }
            return out;
        }
        if (raw instanceof Object[] objects) {
            int[] out = new int[objects.length];
            for (int i = 0; i < objects.length; i++) {
                out[i] = ((Number) objects[i]).intValue();
            }
            return out;
        }
        return new int[0];
    }

    /** 待释放分配行。 */
    private record StaleAlloc(long id, OffsetDateTime lastActiveAt, int[] deviceIndexes) {
    }

    private Array array(Connection con, int[] values) throws java.sql.SQLException {
        return con.createArrayOf("int4", java.util.Arrays.stream(values).boxed().toArray());
    }

    private static void setTimestampOrNow(PreparedStatement ps, int idx, String iso) {
        try {
            ps.setObject(idx, iso == null ? OffsetDateTime.now()
                    : OffsetDateTime.parse(iso), Types.TIMESTAMP_WITH_TIMEZONE);
        } catch (Exception ex) {
            try {
                ps.setObject(idx, OffsetDateTime.now(), Types.TIMESTAMP_WITH_TIMEZONE);
            } catch (java.sql.SQLException ignored) {
                // ignore
            }
        }
    }

    private static long nz(Long value) {
        return value == null ? 0L : value;
    }

    private static void setNullableInt(PreparedStatement ps, int idx, Integer value) throws java.sql.SQLException {
        if (value == null) {
            ps.setNull(idx, Types.INTEGER);
        } else {
            ps.setInt(idx, value);
        }
    }

    /** 简易雪花 ID：毫秒时间戳 << 20 + 自增序列。 */
    private static final java.util.concurrent.atomic.AtomicLong SEQ =
            new java.util.concurrent.atomic.AtomicLong(0);

    private static long _snowflake() {
        return (System.currentTimeMillis() << 20) | (SEQ.incrementAndGet() & 0xFFFFF);
    }
}
