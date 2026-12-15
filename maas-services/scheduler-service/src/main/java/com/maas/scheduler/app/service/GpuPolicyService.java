/*
 * AI-MaaS - AI Model as a Service Platform
 * Copyright (c) 2026 清如许 <solomonxu@163.com>
 * SPDX-License-Identifier: Apache-2.0
 */

package com.maas.scheduler.app.service;

import com.maas.common.core.error.ErrorCode;
import com.maas.common.core.exception.BizException;
import com.maas.common.core.tenant.TenantContext;
import com.maas.scheduler.adapter.web.dto.GpuPolicyUpdateRequest;
import com.maas.scheduler.adapter.web.dto.GpuResponses;
import com.maas.scheduler.app.support.Ids;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.time.OffsetDateTime;
import java.util.List;
import java.util.Set;

/**
 * GPU 策略服务（M2）：空闲卸载阈值与唤醒策略的读写与生效解析。
 *
 * <p>分层：app。解析优先级：endpoint 精确 → runtime → global → 内置默认。</p>
 */
@Service
public class GpuPolicyService {

    private static final Logger log = LoggerFactory.getLogger(GpuPolicyService.class);
    private static final Set<String> SCOPES = Set.of("global", "runtime", "endpoint");
    /** 内置默认（无任何策略时）。 */
    private static final int DEFAULT_IDLE_TTL = 0;
    private static final boolean DEFAULT_WAKE_ON_REQUEST = false;
    private static final int DEFAULT_MAX_WAKEUPS = 2;
    private static final boolean DEFAULT_UNFREE_TRAINING = false;

    private final JdbcTemplate jdbc;

    public GpuPolicyService(JdbcTemplate jdbc) {
        this.jdbc = jdbc;
    }

    /**
     * 列出当前租户全部策略。
     *
     * @return 策略列表（按 scope/scope_key）
     */
    public List<GpuResponses.PolicyView> list() {
        long tenantId = TenantContext.getTenantId();
        return jdbc.query(SELECT_SQL + " WHERE tenant_id=? ORDER BY scope, scope_key",
                this::map, tenantId);
    }

    /**
     * 解析生效策略（endpoint/runtime → global → 默认）。
     *
     * @param scope    范围类型
     * @param scopeKey 范围键（global 忽略）
     * @return 生效策略
     */
    public GpuResponses.PolicyView effective(String scope, String scopeKey) {
        return effective(scope, scopeKey, null);
    }

    /**
     * 解析生效策略（endpoint → runtime → global → 默认）。
     *
     * @param scope      范围类型
     * @param scopeKey   范围键（global 忽略）
     * @param runtimeKey runtime 范围键（供 endpoint 未配置时向下回退），可空
     * @return 生效策略
     */
    public GpuResponses.PolicyView effective(String scope, String scopeKey, String runtimeKey) {
        long tenantId = TenantContext.getTenantId();
        if (scope == null || scope.isBlank()) {
            scope = "global";
        }
        if (!SCOPES.contains(scope)) {
            throw new BizException(ErrorCode.INVALID_PARAM, "非法 scope: " + scope);
        }
        if (!"global".equals(scope) && scopeKey != null && !scopeKey.isBlank()) {
            List<GpuResponses.PolicyView> exact = jdbc.query(
                    SELECT_SQL + " WHERE tenant_id=? AND scope=? AND scope_key=?",
                    this::map, tenantId, scope, scopeKey);
            if (!exact.isEmpty()) {
                return exact.get(0);
            }
        }
        if ("endpoint".equals(scope) && runtimeKey != null && !runtimeKey.isBlank()) {
            List<GpuResponses.PolicyView> runtime = jdbc.query(
                    SELECT_SQL + " WHERE tenant_id=? AND scope='runtime' AND scope_key=?",
                    this::map, tenantId, runtimeKey);
            if (!runtime.isEmpty()) {
                return runtime.get(0);
            }
        }
        List<GpuResponses.PolicyView> global = jdbc.query(
                SELECT_SQL + " WHERE tenant_id=? AND scope='global' AND scope_key=''",
                this::map, tenantId);
        return global.isEmpty() ? defaults() : global.get(0);
    }

    /**
     * upsert 策略。
     *
     * @param scope   范围类型
     * @param request 更新请求
     * @return 更新后的策略
     */
    @Transactional
    public GpuResponses.PolicyView upsert(String scope, GpuPolicyUpdateRequest request) {
        if (!SCOPES.contains(scope)) {
            throw new BizException(ErrorCode.INVALID_PARAM, "非法 scope: " + scope);
        }
        long tenantId = TenantContext.getTenantId();
        String key = "global".equals(scope) ? "" : (request.scopeKey() == null ? "" : request.scopeKey());
        boolean wake = Boolean.TRUE.equals(request.wakeOnRequest());
        int maxWakeups = request.maxConcurrentWakeups() == null ? DEFAULT_MAX_WAKEUPS
                : request.maxConcurrentWakeups();
        boolean unfree = Boolean.TRUE.equals(request.unfreeTraining());
        int updated = jdbc.update("UPDATE gpu.gpu_policy SET idle_ttl_seconds=?, wake_on_request=?,"
                        + " max_concurrent_wakeups=?, unfree_training=?, updated_at=now()"
                        + " WHERE tenant_id=? AND scope=? AND scope_key=?",
                request.idleTtlSeconds(), wake, maxWakeups, unfree, tenantId, scope, key);
        if (updated == 0) {
            jdbc.update("INSERT INTO gpu.gpu_policy (id, tenant_id, scope, scope_key, idle_ttl_seconds,"
                            + " wake_on_request, max_concurrent_wakeups, unfree_training,"
                            + " created_at, updated_at, version)"
                            + " VALUES (?, ?, ?, ?, ?, ?, ?, ?, now(), now(), 0)",
                    Ids.next(), tenantId, scope, key, request.idleTtlSeconds(), wake, maxWakeups, unfree);
        }
        log.info("[GPU POLICY] upsert tenant={} scope={} key={} idleTtl={}s wake={} maxWakeups={}",
                tenantId, scope, key, request.idleTtlSeconds(), wake, maxWakeups);
        return effective(scope, key);
    }

    private GpuResponses.PolicyView defaults() {
        return new GpuResponses.PolicyView(null, TenantContext.getTenantId(), "global", "",
                DEFAULT_IDLE_TTL, DEFAULT_WAKE_ON_REQUEST, DEFAULT_MAX_WAKEUPS,
                DEFAULT_UNFREE_TRAINING, null);
    }

    private static final String SELECT_SQL =
            "SELECT id, tenant_id, scope, scope_key, idle_ttl_seconds, wake_on_request,"
                    + " max_concurrent_wakeups, unfree_training, updated_at FROM gpu.gpu_policy";

    private GpuResponses.PolicyView map(java.sql.ResultSet rs, int i) throws java.sql.SQLException {
        return new GpuResponses.PolicyView(rs.getLong("id"), rs.getLong("tenant_id"),
                rs.getString("scope"), rs.getString("scope_key"), rs.getInt("idle_ttl_seconds"),
                rs.getBoolean("wake_on_request"), rs.getInt("max_concurrent_wakeups"),
                rs.getBoolean("unfree_training"),
                rs.getObject("updated_at", OffsetDateTime.class));
    }
}
