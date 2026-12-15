/*
 * AI-MaaS - AI Model as a Service Platform
 * Copyright (c) 2026 清如许 <solomonxu@163.com>
 * SPDX-License-Identifier: Apache-2.0
 */

package com.maas.scheduler.app.service;

import com.baomidou.mybatisplus.core.toolkit.IdWorker;
import com.maas.common.core.error.ErrorCode;
import com.maas.common.core.exception.BizException;
import com.maas.common.core.tenant.TenantContext;
import com.maas.common.web.security.UserContext;
import com.maas.scheduler.adapter.web.dto.GpuBreakGlassRequest;
import com.maas.scheduler.adapter.web.dto.GpuResponses;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Service;

import java.time.OffsetDateTime;
import java.util.List;

/**
 * GPU break-glass：管理员限时启用静态预留预算。
 *
 * <p>分层：app。只负责窗口和审计；准入仍由 {@link GpuLeaseService} 校验实际 free。</p>
 */
@Service
public class GpuBreakGlassService {

    private static final Logger log = LoggerFactory.getLogger(GpuBreakGlassService.class);
    private final JdbcTemplate jdbc;
    private final long maxBudgetMb;

    public GpuBreakGlassService(JdbcTemplate jdbc,
                                @Value("${maas.gpu.break-glass.max-budget-mb:8192}")
                                long maxBudgetMb) {
        this.jdbc = jdbc;
        this.maxBudgetMb = Math.max(1, maxBudgetMb);
    }

    /**
     * 当前有效窗口。
     *
     * @param tenantId 租户
     * @return 窗口视图，无有效窗口返回 null
     */
    public GpuResponses.BreakGlassView active(long tenantId) {
        List<GpuResponses.BreakGlassView> rows = jdbc.query("""
                SELECT id, tenant_id, actor, reason, budget_mb, expires_at, revoked_at, created_at
                FROM gpu_break_glass
                WHERE tenant_id=? AND revoked_at IS NULL AND expires_at > now()
                ORDER BY created_at DESC LIMIT 1
                """, (rs, i) -> map(rs, tenantId), tenantId);
        return rows.isEmpty() ? null : rows.get(0);
    }

    /**
     * 开启窗口；已有窗口自动关闭。
     *
     * @param request 开启请求
     * @return 新窗口
     */
    public GpuResponses.BreakGlassView open(GpuBreakGlassRequest request) {
        if (request.budgetMb() > maxBudgetMb) {
            throw new BizException(ErrorCode.INVALID_PARAM,
                    "break-glass 预算不能超过 " + maxBudgetMb + " MiB");
        }
        if (request.reason() == null || request.reason().isBlank()) {
            throw new BizException(ErrorCode.INVALID_PARAM, "break-glass 原因不能为空");
        }
        long tenantId = TenantContext.getTenantId();
        String actor = actor();
        OffsetDateTime now = OffsetDateTime.now();
        jdbc.update("""
                UPDATE gpu_break_glass SET revoked_at=?
                WHERE tenant_id=? AND revoked_at IS NULL AND expires_at > now()
                """, now, tenantId);
        long id = IdWorker.getId();
        jdbc.update("""
                INSERT INTO gpu_break_glass
                  (id, tenant_id, actor, reason, budget_mb, expires_at, created_at)
                VALUES (?, ?, ?, ?, ?, ?, ?)
                """, id, tenantId, actor, request.reason().trim(), request.budgetMb(),
                now.plusSeconds(request.durationSeconds()), now);
        audit("break_glass_open", actor, request.reason(),
                "budgetMb=" + request.budgetMb() + " durationSeconds=" + request.durationSeconds());
        log.warn("[GPU BREAK GLASS] opened actor={} budgetMb={} duration={}s reason={}",
                actor, request.budgetMb(), request.durationSeconds(), request.reason());
        return active(tenantId);
    }

    /**
     * 提前关闭当前窗口。
     *
     * @param reason 关闭原因
     */
    public void close(String reason) {
        long tenantId = TenantContext.getTenantId();
        String actor = actor();
        int updated = jdbc.update("""
                UPDATE gpu_break_glass SET revoked_at=now()
                WHERE tenant_id=? AND revoked_at IS NULL AND expires_at > now()
                """, tenantId);
        if (updated > 0) {
            audit("break_glass_close", actor, reason, "closed=true");
            log.warn("[GPU BREAK GLASS] closed actor={} reason={}", actor, reason);
        }
    }

    /** 当前窗口已占用的 break-glass 预算。 */
    public long usedMb(long tenantId) {
        Long used = jdbc.queryForObject("""
                SELECT COALESCE(sum(required_mb), 0) FROM gpu_lease
                WHERE tenant_id=? AND break_glass=TRUE
                  AND state IN ('RESERVED','RUNNING') AND expires_at > now()
                """, Long.class, tenantId);
        return used == null ? 0 : used;
    }

    /** 记录 break-glass 审计事件。 */
    private void audit(String type, String actor, String reason, String detail) {
        try {
            jdbc.update("""
                    INSERT INTO gpu_event (id, tenant_id, type, actor, reason, detail_json, created_at)
                    VALUES (?, ?, ?, ?, ?, ?::jsonb, now())
                    """, IdWorker.getId(), TenantContext.getTenantId(), type,
                    truncate(actor, 16), truncate(reason, 128), "{\"detail\":\"" + escape(detail) + "\"}");
        } catch (Exception ex) {  // noqa: BLE001 - 审计失败不影响窗口
            log.warn("[GPU BREAK GLASS] audit failed type={}: {}", type, ex.getMessage());
        }
    }

    /** 当前操作者。 */
    private static String actor() {
        UserContext ctx = UserContext.get();
        if (ctx == null) {
            return "api";
        }
        return ctx.getUsername() == null ? "user:" + ctx.getUserId() : ctx.getUsername();
    }

    private static String truncate(String value, int max) {
        if (value == null) {
            return null;
        }
        return value.length() <= max ? value : value.substring(0, max);
    }

    private static String escape(String value) {
        return value == null ? "" : value.replace("\\", "\\\\").replace("\"", "\\\"");
    }

    /** 行映射。 */
    private GpuResponses.BreakGlassView map(java.sql.ResultSet rs, long tenantId)
            throws java.sql.SQLException {
        return new GpuResponses.BreakGlassView(
                rs.getLong("id"), tenantId, rs.getString("actor"), rs.getString("reason"),
                rs.getLong("budget_mb"), usedMb(tenantId),
                rs.getObject("expires_at", OffsetDateTime.class),
                rs.getObject("revoked_at", OffsetDateTime.class),
                rs.getObject("created_at", OffsetDateTime.class), true);
    }
}
