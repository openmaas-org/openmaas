/*
 * AI-MaaS - AI Model as a Service Platform
 * Copyright (c) 2026 清如许 <solomonxu@163.com>
 * SPDX-License-Identifier: Apache-2.0
 */

package com.maas.scheduler.app.service;

import com.maas.common.core.error.ErrorCode;
import com.maas.common.core.exception.BizException;
import com.maas.common.core.result.PageResult;
import com.maas.common.core.tenant.TenantContext;
import com.fasterxml.jackson.databind.DeserializationFeature;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.fasterxml.jackson.databind.SerializationFeature;
import java.time.OffsetDateTime;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Service;

/**
 * GPU 阈值告警：规则 CRUD、按租户/范围定时评估、事件与多渠道通知。
 *
 * <p>条件为“持续满足”：{@code duration_seconds} 窗口内原始样本全部满足比较条件即触发；
 * 恢复：窗口内不再满足则关闭。规则仅支持白名单指标与比较符，避免表达式注入。</p>
 */
@Service
public class GpuAlertService {

    private static final Logger log = LoggerFactory.getLogger(GpuAlertService.class);
    private static final ObjectMapper JSON = new ObjectMapper().findAndRegisterModules()
            .disable(SerializationFeature.WRITE_DATES_AS_TIMESTAMPS)
            .disable(DeserializationFeature.ADJUST_DATES_TO_CONTEXT_TIME_ZONE);

    /** 指标 → 原始列（白名单）。 */
    private static final Map<String, String> METRIC_COLUMNS = Map.of(
            "util_percent", "util_percent",
            "memory_utilization", "memory_utilization",
            "temp_c", "temp_c",
            "power_w", "power_w",
            "vram_used_bytes", "vram_used_bytes");

    /** 事件指标 → gpu_event.type 或 type:phase（窗口内计数）。 */
    private static final Map<String, String> EVENT_METRICS = Map.of(
            "idle_unload_count", "idle_unload",
            "guard_unload_count", "guard_unload",
            "cache_eviction_count", "cache_eviction",
            "observed_mismatch_count", "observed_mismatch",
            "known_resident_count", "known_resident",
            "lease_timeout_count", "lease:lease_timeout",
            "orphaned_count", "lease:orphaned");

    private final JdbcTemplate jdbc;
    private final GpuAlertNotifier notifier;
    private final GpuAlertContextBuilder contextBuilder;

    public GpuAlertService(JdbcTemplate jdbc, GpuAlertNotifier notifier,
                           GpuAlertContextBuilder contextBuilder) {
        this.jdbc = jdbc;
        this.notifier = notifier;
        this.contextBuilder = contextBuilder;
    }

    /** 告警规则。 */
    public record Rule(Long id, Long tenantId, String name, String metric, String operator, double threshold,
                       int durationSeconds, String severity, String channel, String target, String scope,
                       String scopeNodeId, Integer scopeDeviceIndex, boolean enabled, OffsetDateTime updatedAt) {
    }

    /** 告警事件。 */
    public record Event(Long id, Long ruleId, String nodeId, Integer deviceIndex, String metric,
                        Double value, String severity, String status, String message,
                        OffsetDateTime firedAt, OffsetDateTime resolvedAt, OffsetDateTime createdAt) {
    }

    /** 当前租户规则列表。 */
    public List<Rule> listRules() {
        return jdbc.query(RULE_SQL + " WHERE tenant_id=? ORDER BY id", this::mapRule, TenantContext.getTenantId());
    }

    /** 新建/更新规则。 */
    public void saveRule(Long id, Rule rule) {
        long tenantId = TenantContext.getTenantId();
        validate(rule);
        if (id == null) {
            jdbc.update("INSERT INTO gpu.gpu_alert_rule (id, tenant_id, name, metric, operator, threshold,"
                            + " duration_seconds, severity, channel, target, scope, scope_node_id,"
                            + " scope_device_index, webhook, enabled, created_at, updated_at)"
                            + " VALUES (?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, now(), now())",
                    com.baomidou.mybatisplus.core.toolkit.IdWorker.getId(), tenantId, rule.name(), rule.metric(),
                    rule.operator(), rule.threshold(), rule.durationSeconds(), rule.severity(),
                    rule.channel() == null ? "webhook" : rule.channel(), rule.target(),
                    rule.scope() == null ? "all" : rule.scope(), rule.scopeNodeId(), rule.scopeDeviceIndex(),
                    rule.target(), rule.enabled() ? 1 : 0);
        } else {
            jdbc.update("UPDATE gpu.gpu_alert_rule SET name=?, metric=?, operator=?, threshold=?,"
                            + " duration_seconds=?, severity=?, channel=?, target=?, scope=?, scope_node_id=?,"
                            + " scope_device_index=?, enabled=?, updated_at=now() WHERE id=? AND tenant_id=?",
                    rule.name(), rule.metric(), rule.operator(), rule.threshold(), rule.durationSeconds(),
                    rule.severity(), rule.channel() == null ? "webhook" : rule.channel(), rule.target(),
                    rule.scope() == null ? "all" : rule.scope(), rule.scopeNodeId(), rule.scopeDeviceIndex(),
                    rule.enabled() ? 1 : 0, id, tenantId);
            if (!rule.enabled()) {
                resolveFiringEvents(tenantId, id);
            }
        }
    }

    /** 删除规则。 */
    public void deleteRule(Long id) {
        long tenantId = TenantContext.getTenantId();
        resolveFiringEvents(tenantId, id);
        jdbc.update("DELETE FROM gpu.gpu_alert_rule WHERE id=? AND tenant_id=?", id, tenantId);
    }

    /** 规则停用/删除时闭环仍在 firing 的事件，避免残留告警。 */
    private void resolveFiringEvents(long tenantId, long ruleId) {
        int count = jdbc.update("""
                UPDATE gpu.gpu_alert_event
                SET status='resolved', resolved_at=COALESCE(resolved_at, now())
                WHERE tenant_id=? AND rule_id=? AND status='firing'
                """, tenantId, ruleId);
        if (count > 0) {
            log.info("[GPU ALERT] rule disabled, resolved firing events ruleId={} count={}",
                    ruleId, count);
        }
    }

    /** 事件分页（当前租户）。 */
    public PageResult<Event> listEvents(String status, int page, int size) {
        long tenantId = TenantContext.getTenantId();
        String where = " WHERE tenant_id=?" + (status == null || status.isBlank() ? "" : " AND status=?");
        Object[] countArgs = status == null || status.isBlank()
                ? new Object[]{tenantId} : new Object[]{tenantId, status};
        Long total = jdbc.queryForObject("SELECT count(*) FROM gpu.gpu_alert_event" + where, Long.class, countArgs);
        long p = Math.max(1, page);
        long s = Math.max(1, Math.min(size, 200));
        Object[] args = status == null || status.isBlank()
                ? new Object[]{tenantId, s, (p - 1) * s} : new Object[]{tenantId, status, s, (p - 1) * s};
        List<Event> items = jdbc.query("SELECT * FROM gpu.gpu_alert_event" + where
                        + " ORDER BY created_at DESC LIMIT ? OFFSET ?", this::mapEvent, args);
        return PageResult.of(p, s, total == null ? 0 : total, items);
    }

    /** 评估全部启用规则（跨租户；按规则范围过滤）。 */
    public void evaluate() {
        for (Rule rule : enabledRules()) {
            String eventType = EVENT_METRICS.get(rule.metric());
            String column = METRIC_COLUMNS.get(rule.metric());
            if (eventType == null && column == null) {
                continue;
            }
            List<Map<String, Object>> satisfied = eventType != null
                    ? queryEventSatisfied(rule, eventType) : querySatisfied(rule, column);
            List<Event> firing = firingEvents(rule.id());
            for (Map<String, Object> row : satisfied) {
                String nodeId = (String) row.get("node_id");
                Integer deviceIndex = (Integer) row.get("device_index");
                boolean active = firing.stream().anyMatch(e -> sameTarget(e, nodeId, deviceIndex));
                if (!active) {
                    fire(rule, nodeId, deviceIndex, ((Number) row.get("value")).doubleValue());
                }
            }
            for (Event e : firing) {
                boolean still = satisfied.stream().anyMatch(r -> sameTarget(e,
                        (String) r.get("node_id"), (Integer) r.get("device_index")));
                if (!still) {
                    resolve(rule, e);
                }
            }
        }
    }

    /** 命中规则的 (node, device) 及其值（窗口内全部样本满足；按 scope 过滤）。 */
    private List<Map<String, Object>> querySatisfied(Rule rule, String column) {
        StringBuilder sql = new StringBuilder("SELECT node_id, device_index, max(").append(column).append(") AS value")
                .append(" FROM gpu.gpu_metric WHERE time >= now() - make_interval(secs => ?)")
                .append(" AND ").append(column).append(" IS NOT NULL");
        List<Object> args = new ArrayList<>();
        args.add(rule.durationSeconds());
        if ("node".equals(rule.scope()) || "device".equals(rule.scope())) {
            sql.append(" AND node_id = ?");
            args.add(rule.scopeNodeId());
        }
        if ("device".equals(rule.scope())) {
            sql.append(" AND device_index = ?");
            args.add(rule.scopeDeviceIndex());
        }
        sql.append(" GROUP BY node_id, device_index HAVING bool_and(").append(column).append(" ")
                .append(rule.operator()).append(" ?) AND count(*) >= 1");
        args.add(rule.threshold());
        return jdbc.queryForList(sql.toString(), args.toArray());
    }

    /** 命中事件窗口的 (node, device) 及计数；支持 type 或 type:phase。 */
    private List<Map<String, Object>> queryEventSatisfied(Rule rule, String eventSpec) {
        String[] parts = eventSpec.split(":", 2);
        String eventType = parts[0];
        String phase = parts.length > 1 ? parts[1] : null;
        StringBuilder sql = new StringBuilder("SELECT node_id, NULL::int AS device_index,"
                + " count(*)::float8 AS value FROM gpu.gpu_event"
                + " WHERE tenant_id=? AND type=? AND created_at >= now() - make_interval(secs => ?)");
        List<Object> args = new ArrayList<>();
        args.add(rule.tenantId());
        args.add(eventType);
        args.add(rule.durationSeconds());
        if (phase != null) {
            sql.append(" AND phase=?");
            args.add(phase);
        }
        if ("node".equals(rule.scope()) || "device".equals(rule.scope())) {
            sql.append(" AND node_id = ?");
            args.add(rule.scopeNodeId());
        }
        if ("device".equals(rule.scope())) {
            sql.append(" AND device_index = ?");
            args.add(rule.scopeDeviceIndex());
        }
        sql.append(" GROUP BY node_id HAVING count(*) ").append(rule.operator()).append(" ?");
        args.add(rule.threshold());
        return jdbc.queryForList(sql.toString(), args.toArray());
    }

    /** 同一节点/卡目标判断（事件规则的 device 可空）。 */
    private static boolean sameTarget(Event event, String nodeId, Integer deviceIndex) {
        return Objects.equals(event.nodeId(), nodeId) && Objects.equals(event.deviceIndex(), deviceIndex);
    }

    private List<Rule> enabledRules() {
        return jdbc.query(RULE_SQL + " WHERE enabled=1", this::mapRule);
    }

    private List<Event> firingEvents(Long ruleId) {
        return jdbc.query("SELECT * FROM gpu.gpu_alert_event WHERE rule_id=? AND status='firing'", this::mapEvent, ruleId);
    }

    private void fire(Rule rule, String nodeId, Integer deviceIndex, double value) {
        long eventId = com.baomidou.mybatisplus.core.toolkit.IdWorker.getId();
        OffsetDateTime now = OffsetDateTime.now();
        GpuAlertContext context;
        try {
            context = contextBuilder.build(rule, eventId, nodeId, deviceIndex, value, now);
        } catch (RuntimeException ex) {  // noqa: BLE001 - 上下文构建失败不阻断告警
            log.warn("[GPU ALERT] context build failed rule={} node={}: {}", rule.name(), nodeId, ex.getMessage());
            context = contextBuilder.fallback(rule, new Event(eventId, rule.id(), nodeId, deviceIndex,
                    rule.metric(), value, rule.severity(), "firing",
                    "节点 " + nodeId + " 触发规则 " + rule.name(), now, null, now));
        }
        String contextJson = toJson(context);
        jdbc.update("INSERT INTO gpu.gpu_alert_event (id, tenant_id, rule_id, node_id, device_index, metric,"
                        + " value, severity, status, message, context_json, fired_at, created_at)"
                        + " VALUES (?, ?, ?, ?, ?, ?, ?, ?, 'firing', ?, ?::jsonb, ?, now())",
                eventId, rule.tenantId(), rule.id(), nodeId, deviceIndex, rule.metric(), value,
                rule.severity(), context.summary(), contextJson, now);
        log.warn("[GPU ALERT] FIRING rule={} node={} dev={} value={}", rule.name(), nodeId, deviceIndex, value);
        notifier.notifyAlert(rule.channel(), rule.target(), context);
    }

    private void resolve(Rule rule, Event event) {
        OffsetDateTime now = OffsetDateTime.now();
        GpuAlertContext base = loadContext(event, rule);
        GpuAlertContext context = base.resolved(now);
        String contextJson = toJson(context);
        jdbc.update("UPDATE gpu.gpu_alert_event SET status='resolved', resolved_at=?, context_json=?::jsonb"
                        + " WHERE id=?", now, contextJson, event.id());
        log.info("[GPU ALERT] resolved rule={} node={} dev={}", rule.name(), event.nodeId(), event.deviceIndex());
        notifier.notifyAlert(rule.channel(), rule.target(), context);
    }

    /** 读取触发时上下文；缺失时降级。 */
    private GpuAlertContext loadContext(Event event, Rule rule) {
        try {
            List<String> rows = jdbc.query("SELECT context_json::text FROM gpu.gpu_alert_event WHERE id=?",
                    (rs, i) -> rs.getString(1), event.id());
            if (!rows.isEmpty() && rows.get(0) != null && !rows.get(0).isBlank()) {
                return JSON.readValue(rows.get(0), GpuAlertContext.class);
            }
        } catch (Exception ex) {  // noqa: BLE001 - 上下文损坏时降级
            log.warn("[GPU ALERT] context read failed id={}: {}", event.id(), ex.getMessage());
        }
        return contextBuilder.fallback(rule, event);
    }

    /** 上下文序列化；失败不阻断告警。 */
    private static String toJson(GpuAlertContext context) {
        try {
            return JSON.writeValueAsString(context);
        } catch (Exception ex) {  // noqa: BLE001
            log.warn("[GPU ALERT] context serialize failed id={}: {}", context.incidentId(), ex.getMessage());
            return null;
        }
    }

    private Rule mapRule(java.sql.ResultSet rs, int i) throws java.sql.SQLException {
        return new Rule(rs.getLong("id"), rs.getLong("tenant_id"), rs.getString("name"), rs.getString("metric"),
                rs.getString("operator"), rs.getDouble("threshold"), rs.getInt("duration_seconds"),
                rs.getString("severity"), rs.getString("channel"), rs.getString("target"), rs.getString("scope"),
                rs.getString("scope_node_id"), (Integer) rs.getObject("scope_device_index"),
                rs.getInt("enabled") == 1, rs.getObject("updated_at", OffsetDateTime.class));
    }

    private Event mapEvent(java.sql.ResultSet rs, int i) throws java.sql.SQLException {
        return new Event(rs.getLong("id"), rs.getLong("rule_id"), rs.getString("node_id"),
                (Integer) rs.getObject("device_index"), rs.getString("metric"), (Double) rs.getObject("value"),
                rs.getString("severity"), rs.getString("status"), rs.getString("message"),
                rs.getObject("fired_at", OffsetDateTime.class), rs.getObject("resolved_at", OffsetDateTime.class),
                rs.getObject("created_at", OffsetDateTime.class));
    }

    private void validate(Rule rule) {
        if (rule.name() == null || rule.name().isBlank()) {
            throw new BizException(ErrorCode.INVALID_PARAM, "规则名不能为空");
        }
        if (!METRIC_COLUMNS.containsKey(rule.metric()) && !EVENT_METRICS.containsKey(rule.metric())) {
            throw new BizException(ErrorCode.INVALID_PARAM, "不支持的指标: " + rule.metric());
        }
        if (!List.of(">", ">=", "<", "<=").contains(rule.operator())) {
            throw new BizException(ErrorCode.INVALID_PARAM, "不支持的比较符: " + rule.operator());
        }
        String scope = rule.scope() == null ? "all" : rule.scope();
        if (!List.of("all", "node", "device").contains(scope)) {
            throw new BizException(ErrorCode.INVALID_PARAM, "不支持的范围: " + scope);
        }
        if (("node".equals(scope) || "device".equals(scope))
                && (rule.scopeNodeId() == null || rule.scopeNodeId().isBlank())) {
            throw new BizException(ErrorCode.INVALID_PARAM, "范围需指定节点");
        }
        if ("device".equals(scope) && rule.scopeDeviceIndex() == null) {
            throw new BizException(ErrorCode.INVALID_PARAM, "device 范围需指定卡序号");
        }
    }

    private static final String RULE_SQL = "SELECT id, tenant_id, name, metric, operator, threshold,"
            + " duration_seconds, severity, channel, target, scope, scope_node_id, scope_device_index,"
            + " enabled, updated_at FROM gpu.gpu_alert_rule";
}
