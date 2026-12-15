/*
 * AI-MaaS - AI Model as a Service Platform
 * Copyright (c) 2026 清如许 <solomonxu@163.com>
 * SPDX-License-Identifier: Apache-2.0
 */

package com.maas.scheduler.app.service;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.maas.common.core.result.PageResult;
import com.maas.common.core.tenant.TenantContext;
import com.maas.scheduler.adapter.web.dto.GpuResponses;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Service;

import java.sql.ResultSet;
import java.sql.SQLException;
import java.time.OffsetDateTime;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;

/**
 * GPU 只读查询服务（M1-⑤）。
 *
 * <p>分层：app。基于 JdbcTemplate 直接读取 gpu schema（只读）。</p>
 */
@Service
public class GpuQueryService {

    private static final ObjectMapper JSON = new ObjectMapper();

    private final JdbcTemplate jdbc;

    public GpuQueryService(JdbcTemplate jdbc) {
        this.jdbc = jdbc;
    }

    /**
     * 集群物理视图：按节点分组。
     *
     * @return 节点列表
     */
    public List<GpuResponses.NodeView> nodes() {
        long tenantId = TenantContext.getTenantId();
        List<String> nodeIds = jdbc.queryForList(
                "SELECT DISTINCT node_id FROM gpu.gpu_device WHERE tenant_id=? ORDER BY node_id",
                String.class, tenantId);
        List<GpuResponses.NodeView> nodes = new ArrayList<>();
        for (String nodeId : nodeIds) {
            String hostname = firstNonBlank(jdbc.queryForList(
                    "SELECT hostname FROM gpu.gpu_device WHERE tenant_id=? AND node_id=?"
                            + " AND hostname IS NOT NULL LIMIT 1", String.class, tenantId, nodeId));
            String ip = firstNonBlank(jdbc.queryForList(
                    "SELECT ip_address FROM gpu.gpu_device WHERE tenant_id=? AND node_id=?"
                            + " AND ip_address IS NOT NULL LIMIT 1", String.class, tenantId, nodeId));
            nodes.add(new GpuResponses.NodeView(nodeId, hostname == null ? nodeId : hostname, ip,
                    devices(nodeId)));
        }
        return nodes;
    }

    /** 取列表首个非空字符串。 */
    /** 读取 bigint[] 为 Long 列表。 */
    private static List<Long> longArray(ResultSet rs, String column) throws SQLException {
        java.sql.Array arr = rs.getArray(column);
        if (arr == null) {
            return List.of();
        }
        Object raw = arr.getArray();
        List<Long> out = new ArrayList<>();
        if (raw instanceof long[] ls) {
            for (long v : ls) {
                out.add(v);
            }
        } else if (raw instanceof Object[] os) {
            for (Object o : os) {
                out.add(((Number) o).longValue());
            }
        }
        return out;
    }

    private static String firstNonBlank(List<String> values) {
        for (String v : values) {
            if (v != null && !v.isBlank()) {
                return v;
            }
        }
        return null;
    }

    /** 集群最新快照（5s 内存缓存，降低仪表盘轮询压力）。 */
    public List<GpuResponses.NodeView> latest() {
        long now = System.currentTimeMillis();
        List<GpuResponses.NodeView> cached = latestCache;
        if (cached != null && now - latestAt < 5000) {
            return cached;
        }
        synchronized (this) {
            if (latestCache != null && System.currentTimeMillis() - latestAt < 5000) {
                return latestCache;
            }
            List<GpuResponses.NodeView> fresh = nodes();
            latestCache = fresh;
            latestAt = System.currentTimeMillis();
            return fresh;
        }
    }

    private volatile List<GpuResponses.NodeView> latestCache;
    private volatile long latestAt;

    /**
     * 单卡时序指标（按 step 秒聚合；默认最近 1 小时、15s）。
     *
     * @param nodeId      节点
     * @param deviceIndex 卡序号
     * @param fromMs      起始（epoch ms，可空=近 1h）
     * @param toMs        结束（epoch ms，可空=now）
     * @param stepSeconds 聚合步长秒（15/60/300）
     * @return 时序点
     */
    public List<GpuResponses.MetricPoint> metrics(String nodeId, int deviceIndex,
                                                  Long fromMs, Long toMs, int stepSeconds) {
        long tenantId = TenantContext.getTenantId();
        long to = toMs != null ? toMs : System.currentTimeMillis();
        long from = fromMs != null ? fromMs : to - 3_600_000L;
        int step = stepSeconds <= 0 ? 15 : Math.max(5, stepSeconds);
        // step>=60 走 1 分钟聚合表（大范围查询更省）；否则走原始表
        String sql = step >= 60
                ? "SELECT to_timestamp(floor(extract(epoch FROM time)/?)*?) AS t,"
                        + " avg(avg_util)::float8 AS util, max(max_mem_used) AS mem_used,"
                        + " avg(avg_mem_util)::float8 AS mem_util, avg(avg_temp)::float8 AS temp,"
                        + " avg(avg_power)::float8 AS power, NULL::float8 AS fan"
                        + " FROM gpu.gpu_metric_1m WHERE tenant_id=? AND node_id=? AND device_index=?"
                        + " AND time >= to_timestamp(?) AND time <= to_timestamp(?)"
                        + " GROUP BY t ORDER BY t LIMIT 5000"
                : "SELECT to_timestamp(floor(extract(epoch FROM time)/?)*?) AS t,"
                        + " avg(util_percent)::float8 AS util, max(vram_used_bytes) AS mem_used,"
                        + " avg(memory_utilization)::float8 AS mem_util, avg(temp_c)::float8 AS temp,"
                        + " avg(power_w)::float8 AS power, avg(fan_speed_pct)::float8 AS fan"
                        + " FROM gpu.gpu_metric WHERE tenant_id=? AND node_id=? AND device_index=?"
                        + " AND time >= to_timestamp(?) AND time <= to_timestamp(?)"
                        + " GROUP BY t ORDER BY t LIMIT 5000";
        return jdbc.query(sql, (rs, i) -> new GpuResponses.MetricPoint(
                        rs.getObject("t", OffsetDateTime.class),
                        rs.getObject("util", Double.class),
                        rs.getObject("mem_used", Long.class),
                        rs.getObject("mem_util", Double.class),
                        rs.getObject("temp", Double.class),
                        rs.getObject("power", Double.class),
                        rs.getObject("fan", Double.class)),
                step, step, tenantId, nodeId, deviceIndex, from / 1000.0, to / 1000.0);
    }

    /**
     * 短窗指标摘要：供 GPU 卡片 sparkline 批量读取，避免逐卡 N+1。
     *
     * @param minutes 时间窗口（分钟）
     * @param points  最大点数
     * @return 每张卡的利用率/显存利用率序列
     */
    public List<GpuResponses.MetricSummaryView> metricSummaries(int minutes, int points) {
        long tenantId = TenantContext.getTenantId();
        int window = Math.max(5, Math.min(60, minutes));
        int limit = Math.max(4, Math.min(60, points));
        Map<String, String> nodeByKey = new java.util.LinkedHashMap<>();
        Map<String, Integer> deviceByKey = new java.util.LinkedHashMap<>();
        Map<String, List<OffsetDateTime>> timeByKey = new java.util.LinkedHashMap<>();
        Map<String, List<Double>> utilByKey = new java.util.LinkedHashMap<>();
        Map<String, List<Double>> memByKey = new java.util.LinkedHashMap<>();
        Map<String, List<Long>> usedByKey = new java.util.LinkedHashMap<>();
        jdbc.query("""
                SELECT time, node_id, device_index, avg_util, avg_mem_util, avg_mem_used
                FROM gpu.gpu_metric_1m
                WHERE tenant_id=? AND time >= now() - make_interval(mins => ?)
                ORDER BY node_id, device_index, time
                """, rs -> {
            String key = rs.getString("node_id") + "#" + rs.getInt("device_index");
            nodeByKey.putIfAbsent(key, rs.getString("node_id"));
            deviceByKey.putIfAbsent(key, rs.getInt("device_index"));
            timeByKey.computeIfAbsent(key, k -> new ArrayList<>())
                    .add(rs.getObject("time", OffsetDateTime.class));
            utilByKey.computeIfAbsent(key, k -> new ArrayList<>()).add(doubleValue(rs, "avg_util"));
            memByKey.computeIfAbsent(key, k -> new ArrayList<>()).add(doubleValue(rs, "avg_mem_util"));
            usedByKey.computeIfAbsent(key, k -> new ArrayList<>()).add(longValue(rs, "avg_mem_used"));
        }, tenantId, window);
        List<GpuResponses.MetricSummaryView> out = new ArrayList<>();
        for (String key : nodeByKey.keySet()) {
            out.add(new GpuResponses.MetricSummaryView(nodeByKey.get(key), deviceByKey.get(key),
                    tail(timeByKey.get(key), limit), tail(utilByKey.get(key), limit),
                    tail(memByKey.get(key), limit), tail(usedByKey.get(key), limit)));
        }
        return out;
    }

    /** 长整数安全转换。 */
    private static Long longValue(ResultSet rs, String column) throws SQLException {
        Number value = (Number) rs.getObject(column);
        return value == null ? null : value.longValue();
    }

    /** float4/float8 安全转 Double。 */
    private static Double doubleValue(ResultSet rs, String column) throws SQLException {
        Number value = (Number) rs.getObject(column);
        return value == null ? null : value.doubleValue();
    }

    /** 取序列尾部，避免卡片曲线过长。 */
    private static <T> List<T> tail(List<T> values, int limit) {
        if (values == null || values.isEmpty()) {
            return List.of();
        }
        int from = Math.max(0, values.size() - limit);
        return new ArrayList<>(values.subList(from, values.size()));
    }

    /**
     * 单卡详情。
     *
     * @param nodeId      节点
     * @param deviceIndex 卡序号
     * @return 卡视图，不存在返回 null
     */
    public GpuResponses.DeviceView device(String nodeId, int deviceIndex) {
        long tenantId = TenantContext.getTenantId();
        List<GpuResponses.DeviceView> list = jdbc.query(
                DEVICE_SQL + " WHERE tenant_id=? AND node_id=? AND device_index=?",
                this::mapDevice, tenantId, nodeId, deviceIndex);
        return list.isEmpty() ? null : list.get(0);
    }

    private List<GpuResponses.DeviceView> devices(String nodeId) {
        long tenantId = TenantContext.getTenantId();
        return jdbc.query(
                DEVICE_SQL + " WHERE tenant_id=? AND node_id=? ORDER BY device_index",
                this::mapDevice, tenantId, nodeId);
    }

    /**
     * 任务级分配分页。
     *
     * @param runtimeType 运行时类型过滤，可空
     * @param status      状态过滤，可空
     * @param page        页码
     * @param size        每页
     * @return 分页结果
     */
    public PageResult<GpuResponses.AllocationView> allocations(String runtimeType, String status,
                                                               long page, long size) {
        long tenantId = TenantContext.getTenantId();
        StringBuilder where = new StringBuilder(" WHERE tenant_id=?");
        List<Object> params = new ArrayList<>(List.of(tenantId));
        if (runtimeType != null && !runtimeType.isBlank()) {
            where.append(" AND runtime_type=?");
            params.add(runtimeType);
        }
        if (status != null && !status.isBlank()) {
            where.append(" AND status=?");
            params.add(status);
        }
        Long total = jdbc.queryForObject("SELECT count(*) FROM gpu.gpu_allocation" + where,
                Long.class, params.toArray());
        List<Object> pageParams = new ArrayList<>(params);
        pageParams.add(size);
        pageParams.add((page - 1) * size);
        List<GpuResponses.AllocationView> records = jdbc.query(
                ALLOC_SQL + where + " ORDER BY created_at DESC LIMIT ? OFFSET ?",
                this::mapAllocation, pageParams.toArray());
        return PageResult.of(page, size, total == null ? 0 : total, records);
    }

    /**
     * 分配详情。
     *
     * @param id 分配 ID
     * @return 分配视图，不存在返回 null
     */
    public GpuResponses.AllocationView allocation(Long id) {
        long tenantId = TenantContext.getTenantId();
        List<GpuResponses.AllocationView> list = jdbc.query(
                ALLOC_SQL + " WHERE tenant_id=? AND id=?", this::mapAllocation, tenantId, id);
        return list.isEmpty() ? null : list.get(0);
    }

    /**
     * 调度事件分页。
     *
     * @param type    事件类型过滤，可空
     * @param nodeId  节点过滤，可空
     * @param page    页码
     * @param size    每页
     * @return 分页结果
     */
    public PageResult<GpuResponses.EventView> events(String type, String nodeId, long page, long size) {
        return events(type, nodeId, null, null, false, page, size);
    }

    /**
     * 调度事件分页（支持时间范围/租约/归档表）。
     *
     * @param type          事件类型，可空
     * @param nodeId        节点，可空
     * @param fromMs        开始（epoch ms），可空
     * @param toMs          结束（epoch ms），可空
     * @param archived      true=查归档表
     * @param page          页码
     * @param size          每页
     * @return 分页结果
     */
    public PageResult<GpuResponses.EventView> events(String type, String nodeId,
                                                    Long fromMs, Long toMs, boolean archived,
                                                    long page, long size) {
        return events(type, nodeId, null, fromMs, toMs, archived, page, size);
    }

    /** 事件分页，支持对象/任务/节点/模型搜索。 */
    public PageResult<GpuResponses.EventView> events(String type, String nodeId, String query,
                                                    Long fromMs, Long toMs, boolean archived,
                                                    long page, long size) {
        long tenantId = TenantContext.getTenantId();
        EventFilter filter = eventFilter(tenantId, type, nodeId, query, fromMs, toMs);
        String table = archived ? "gpu.gpu_event_archive" : "gpu.gpu_event";
        Long total = jdbc.queryForObject("SELECT count(*) FROM " + table + filter.where(),
                Long.class, filter.params().toArray());
        List<Object> pageParams = new ArrayList<>(filter.params());
        pageParams.add(size);
        pageParams.add((page - 1) * size);
        Map<String, String> hostnames = eventHostnames(tenantId);
        List<GpuResponses.EventView> records = jdbc.query(
                (archived ? ARCHIVE_EVENT_SQL : EVENT_SQL) + filter.where()
                        + " ORDER BY created_at DESC LIMIT ? OFFSET ?",
                (rs, i) -> mapEvent(rs, hostnames), pageParams.toArray());
        return PageResult.of(page, size, total == null ? 0 : total, records);
    }

    /**
     * 按一次操作聚合事件：同一 lease/correlation/task/worker 的 30 秒窗口合并。
     *
     * <p>原始事件不删除；聚合只是管理面展示，详情仍返回完整事件链。</p>
     */
    public PageResult<GpuResponses.EventGroupView> eventGroups(String type, String nodeId,
                                                              Long fromMs, Long toMs,
                                                              boolean archived, boolean includeMetrics,
                                                              long page, long size) {
        return eventGroups(type, nodeId, null, fromMs, toMs, archived, includeMetrics, page, size);
    }

    /** 聚合事件分页，搜索在分组前作用于原始事件。 */
    public PageResult<GpuResponses.EventGroupView> eventGroups(String type, String nodeId,
                                                              String query, Long fromMs, Long toMs,
                                                              boolean archived, boolean includeMetrics,
                                                              long page, long size) {
        long tenantId = TenantContext.getTenantId();
        EventFilter filter = eventFilter(tenantId, type, nodeId, query, fromMs, toMs);
        if (!includeMetrics) {
            filter = new EventFilter(filter.where()
                    + " AND type NOT IN ('idle_unload','cache_eviction')", filter.params());
        }
        String table = archived ? "gpu.gpu_event_archive" : "gpu.gpu_event";
        String groupKey = "COALESCE(lease_id::text, correlation_id, task_id, worker_id, '')";
        String bucket = "floor(extract(epoch from created_at) / 30)";
        String groupBy = groupKey + ", " + bucket;
        Long total = jdbc.queryForObject("SELECT count(*) FROM (SELECT 1 FROM " + table
                        + filter.where() + " GROUP BY " + groupBy + ") g",
                Long.class, filter.params().toArray());
        List<Object> pageParams = new ArrayList<>(filter.params());
        pageParams.add(size);
        pageParams.add((page - 1) * size);
        List<GroupRow> groups = jdbc.query("SELECT " + groupKey + " AS gkey, " + bucket
                        + " AS bucket, min(created_at) AS first_at, "
                        + "string_agg(id::text, ',') AS ids FROM " + table + filter.where()
                        + " GROUP BY " + groupBy
                        + " ORDER BY first_at DESC LIMIT ? OFFSET ?",
                (rs, i) -> new GroupRow(rs.getString("gkey"), rs.getDouble("bucket"),
                        rs.getString("ids")), pageParams.toArray());
        if (groups.isEmpty()) {
            return PageResult.of(page, size, total == null ? 0 : total, List.of());
        }
        List<Long> ids = new ArrayList<>();
        for (GroupRow group : groups) {
            if (group.ids() == null) {
                continue;
            }
            for (String raw : group.ids().split(",")) {
                try {
                    ids.add(Long.parseLong(raw));
                } catch (NumberFormatException ignored) {
                    // 坏 ID 不阻断其他事件
                }
            }
        }
        Map<String, String> hostnames = eventHostnames(tenantId);
        Map<Long, GpuResponses.EventView> byId = new java.util.HashMap<>();
        if (!ids.isEmpty()) {
            List<Object> detailParams = new ArrayList<>();
            detailParams.add(tenantId);
            detailParams.addAll(ids);
            String placeholders = String.join(",", java.util.Collections.nCopies(ids.size(), "?"));
            jdbc.query(EVENT_COLUMNS + table + " WHERE tenant_id=? AND id IN (" + placeholders + ")",
                    (rs, i) -> {
                        GpuResponses.EventView event = mapEvent(rs, hostnames);
                        byId.put(event.id(), event);
                        return event;
                    }, detailParams.toArray());
        }
        List<GpuResponses.EventGroupView> out = new ArrayList<>();
        for (GroupRow group : groups) {
            List<GpuResponses.EventView> events = new ArrayList<>();
            if (group.ids() != null) {
                for (String raw : group.ids().split(",")) {
                    try {
                        GpuResponses.EventView event = byId.get(Long.parseLong(raw));
                        if (event != null) {
                            events.add(event);
                        }
                    } catch (NumberFormatException ignored) {
                        // 坏 ID 跳过
                    }
                }
            }
            events.sort(java.util.Comparator.comparing(GpuResponses.EventView::createdAt,
                    java.util.Comparator.nullsLast(java.util.Comparator.naturalOrder())));
            GpuResponses.EventView primary = primaryEvent(events);
            if (primary != null) {
                out.add(new GpuResponses.EventGroupView(primary, events, events.size()));
            }
        }
        return PageResult.of(page, size, total == null ? 0 : total, out);
    }

    /** 事件过滤条件。 */
    private EventFilter eventFilter(long tenantId, String type, String nodeId, String query,
                                    Long fromMs, Long toMs) {
        StringBuilder where = new StringBuilder(" WHERE tenant_id=?");
        List<Object> params = new ArrayList<>(List.of(tenantId));
        if (type != null && !type.isBlank()) {
            where.append(" AND type=?");
            params.add(type);
        }
        if (nodeId != null && !nodeId.isBlank()) {
            where.append(" AND node_id=?");
            params.add(nodeId);
        }
        if (query != null && !query.isBlank()) {
            where.append(" AND (task_id ILIKE ? OR worker_id ILIKE ? OR node_id ILIKE ?")
                    .append(" OR correlation_id ILIKE ? OR lease_id::text ILIKE ?")
                    .append(" OR reason ILIKE ? OR detail_json::text ILIKE ?)");
            String pattern = "%" + query.trim() + "%";
            for (int i = 0; i < 7; i++) {
                params.add(pattern);
            }
        }
        if (fromMs != null) {
            where.append(" AND created_at >= to_timestamp(?)");
            params.add(fromMs / 1000.0);
        }
        if (toMs != null) {
            where.append(" AND created_at <= to_timestamp(?)");
            params.add(toMs / 1000.0);
        }
        return new EventFilter(where.toString(), params);
    }

    /** 聚合组主事件：优先模型卸载/异常，其次最新事件。 */
    private static GpuResponses.EventView primaryEvent(List<GpuResponses.EventView> events) {
        if (events.isEmpty()) return null;
        for (GpuResponses.EventView event : events) {
            if ("resident_unloaded".equals(event.type())) return event;
        }
        for (GpuResponses.EventView event : events) {
            if ("guard_unload".equals(event.type()) || "observed_mismatch".equals(event.type())
                    || "offline".equals(event.type())) return event;
        }
        for (GpuResponses.EventView event : events) {
            if ("lease".equals(event.type()) && "released".equals(event.phase())) return event;
        }
        return events.get(events.size() - 1);
    }

    /** 事件节点主机名映射。 */
    private Map<String, String> eventHostnames(long tenantId) {
        Map<String, String> out = new java.util.HashMap<>();
        jdbc.query("""
                SELECT node_id, hostname FROM gpu.gpu_device WHERE tenant_id=?
                """, rs -> {
            String hostname = rs.getString("hostname");
            if (hostname != null && !hostname.isBlank()) {
                out.putIfAbsent(rs.getString("node_id"), hostname);
            }
        }, tenantId);
        return out;
    }

    /**
     * 单个租约的闭环时间线。
     *
     * @param leaseId 租约 ID
     * @return 按时间升序的事件
     */
    public List<GpuResponses.EventView> leaseTimeline(long leaseId) {
        long tenantId = TenantContext.getTenantId();
        String correlationId = jdbc.query("SELECT task_id FROM gpu.gpu_lease WHERE tenant_id=? AND id=?",
                rs -> rs.next() ? rs.getString(1) : null, tenantId, leaseId);
        String where = " WHERE tenant_id=? AND (lease_id=? OR correlation_id=?)";
        Map<String, String> hostnames = eventHostnames(tenantId);
        return jdbc.query("(" + EVENT_SQL + where + " UNION ALL "
                        + ARCHIVE_EVENT_SQL + where + ") ORDER BY created_at ASC",
                (rs, i) -> mapEvent(rs, hostnames), tenantId, leaseId, correlationId,
                tenantId, leaseId, correlationId);
    }

    /** 事件统一查询 SQL。 */
    private static final String EVENT_COLUMNS = "SELECT id, type, phase, lease_id, correlation_id,"
            + " task_id, worker_id, allocation_id, node_id, device_index, actor, reason,"
            + " detail_json::text AS detail_json, source, created_at FROM ";

    private static final String EVENT_SQL = EVENT_COLUMNS + "gpu.gpu_event";
    private static final String ARCHIVE_EVENT_SQL = EVENT_COLUMNS + "gpu.gpu_event_archive";

    /** 事件行映射。 */
    private GpuResponses.EventView mapEvent(ResultSet rs, int i) throws SQLException {
        return mapEvent(rs, Map.of());
    }

    private GpuResponses.EventView mapEvent(ResultSet rs, Map<String, String> hostnames) throws SQLException {
        Map<String, Object> detail = Map.of();
        String raw = rs.getString("detail_json");
        if (raw != null && !raw.isBlank()) {
            try {
                detail = JSON.readValue(raw, Map.class);
            } catch (Exception ignored) {  // noqa: BLE001 - 损坏详情不阻断时间线
                detail = Map.of("raw", raw);
            }
        }
        return new GpuResponses.EventView(rs.getLong("id"), rs.getString("type"),
                rs.getString("phase"), nullableLong(rs, "lease_id"),
                rs.getString("correlation_id"), rs.getString("task_id"),
                rs.getString("worker_id"), nullableLong(rs, "allocation_id"),
                rs.getString("node_id"), nullableInt(rs, "device_index"),
                rs.getString("actor"), rs.getString("reason"), detail,
                rs.getString("source"), rs.getObject("created_at", OffsetDateTime.class),
                hostnames.get(rs.getString("node_id")));
    }

    // ---------- row mappers ----------
    private static final String DEVICE_SQL =
            "SELECT device_index, vendor, arch, vram_total_bytes, vram_used_bytes, vram_free_bytes,"
                    + " util_percent, temp_c, power_w, state, last_seen_at, pids,"
                    + " containers_json::text AS containers_json FROM gpu.gpu_device";

    private static final String ALLOC_SQL =
            "SELECT id, runtime_type, task_id, node_id, device_indexes, pids, container_name,"
                    + " vram_requested_bytes, vram_used_bytes, priority, status, idle_since,"
                    + " last_active_at, checkpoint_uri, reason, created_at, released_at FROM gpu.gpu_allocation";

    private GpuResponses.DeviceView mapDevice(ResultSet rs, int i) throws SQLException {
        return new GpuResponses.DeviceView(rs.getInt("device_index"), rs.getString("vendor"),
                rs.getString("arch"), rs.getLong("vram_total_bytes"), rs.getLong("vram_used_bytes"),
                rs.getLong("vram_free_bytes"), nullableInt(rs, "util_percent"),
                nullableInt(rs, "temp_c"), nullableInt(rs, "power_w"), rs.getString("state"),
                rs.getObject("last_seen_at", OffsetDateTime.class), longArray(rs, "pids"),
                parseContainers(rs.getString("containers_json")));
    }

    /** 解析设备容器快照；坏 JSON 不影响设备主数据。 */
    private static List<GpuResponses.ContainerView> parseContainers(String json) {
        if (json == null || json.isBlank()) {
            return List.of();
        }
        try {
            JsonNode root = JSON.readTree(json);
            if (!root.isArray()) {
                return List.of();
            }
            List<GpuResponses.ContainerView> out = new ArrayList<>();
            for (JsonNode node : root) {
                List<Long> pids = new ArrayList<>();
                JsonNode pidsNode = node.get("pids");
                if (pidsNode != null && pidsNode.isArray()) {
                    for (JsonNode pid : pidsNode) {
                        if (pid.isNumber()) {
                            pids.add(pid.longValue());
                        }
                    }
                }
                out.add(new GpuResponses.ContainerView(
                        text(node, "name"), text(node, "componentId"), text(node, "taskId"),
                        text(node, "runtimeType"), node.hasNonNull("vramUsedBytes")
                                ? node.get("vramUsedBytes").longValue() : null, pids));
            }
            return out;
        } catch (Exception ex) {  // noqa: BLE001 - 快照损坏时降级为空
            return List.of();
        }
    }

    /** 读取 JSON 文本字段。 */
    private static String text(JsonNode node, String field) {
        JsonNode value = node.get(field);
        return value == null || value.isNull() ? null : value.asText();
    }

    private GpuResponses.AllocationView mapAllocation(ResultSet rs, int i) throws SQLException {
        return new GpuResponses.AllocationView(rs.getLong("id"), rs.getString("runtime_type"),
                rs.getString("task_id"), rs.getString("node_id"), intArray(rs, "device_indexes"),
                rs.getString("container_name"), nullableLong(rs, "vram_requested_bytes"),
                rs.getLong("vram_used_bytes"), rs.getString("priority"), rs.getString("status"),
                longArray(rs, "pids"),
                rs.getObject("idle_since", OffsetDateTime.class),
                rs.getObject("last_active_at", OffsetDateTime.class), rs.getString("checkpoint_uri"),
                rs.getString("reason"), rs.getObject("created_at", OffsetDateTime.class),
                rs.getObject("released_at", OffsetDateTime.class));
    }

    private static List<Integer> intArray(ResultSet rs, String column) throws SQLException {
        java.sql.Array array = rs.getArray(column);
        if (array == null) {
            return List.of();
        }
        Object raw = array.getArray();
        List<Integer> values = new ArrayList<>();
        if (raw instanceof Integer[] ints) {
            values.addAll(List.of(ints));
        } else if (raw instanceof Object[] objects) {
            for (Object o : objects) {
                values.add(((Number) o).intValue());
            }
        }
        return values;
    }

    private static Long nullableLong(ResultSet rs, int index) throws SQLException {
        long v = rs.getLong(index);
        return rs.wasNull() ? null : v;
    }

    private static Long nullableLong(ResultSet rs, String column) throws SQLException {
        long v = rs.getLong(column);
        return rs.wasNull() ? null : v;
    }

    private static Integer nullableInt(ResultSet rs, int index) throws SQLException {
        int v = rs.getInt(index);
        return rs.wasNull() ? null : v;
    }

    private static Integer nullableInt(ResultSet rs, String column) throws SQLException {
        int v = rs.getInt(column);
        return rs.wasNull() ? null : v;
    }

    /** 事件过滤条件。 */
    private record EventFilter(String where, List<Object> params) {
    }

    /** 聚合组 SQL 行。 */
    private record GroupRow(String key, double bucket, String ids) {
    }
}
