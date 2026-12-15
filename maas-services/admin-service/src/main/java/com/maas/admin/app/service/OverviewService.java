/*
 * AI-MaaS - AI Model as a Service Platform
 * Copyright (c) 2026 清如许 <solomonxu@163.com>
 * SPDX-License-Identifier: Apache-2.0
 */

package com.maas.admin.app.service;

import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Service;

/**
 * 概览统计服务。
 *
 * <p>分层：app。统计管理面数据（租户/用户/角色/近 24h 审计）。</p>
 */
@Service
public class OverviewService {

    private final JdbcTemplate jdbc;

    public OverviewService(JdbcTemplate jdbc) {
        this.jdbc = jdbc;
    }

    /** 概览数据。 */
    public record Overview(long tenantCount, long userCount, long roleCount, long auditLast24h) {
    }

    /**
     * 统计。
     *
     * @param tenantId 当前租户（用户/审计按租户；租户/角色为全局）
     * @return 概览
     */
    public Overview overview(long tenantId) {
        long tenants = count("SELECT count(*) FROM tenant");
        long users = count("SELECT count(*) FROM sys_user WHERE tenant_id=?", tenantId);
        long roles = count("SELECT count(*) FROM role WHERE tenant_id=0");
        long audits = count("SELECT count(*) FROM audit_log WHERE tenant_id=?"
                + " AND created_at > now() - interval '24 hours'", tenantId);
        return new Overview(tenants, users, roles, audits);
    }

    private long count(String sql, Object... args) {
        Long value = jdbc.queryForObject(sql, Long.class, args);
        return value == null ? 0 : value;
    }
}
