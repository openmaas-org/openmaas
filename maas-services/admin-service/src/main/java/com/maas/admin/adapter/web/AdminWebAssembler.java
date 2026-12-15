/*
 * AI-MaaS - AI Model as a Service Platform
 * Copyright (c) 2026 清如许 <solomonxu@163.com>
 * SPDX-License-Identifier: Apache-2.0
 */

package com.maas.admin.adapter.web;

import com.maas.admin.adapter.web.dto.AuditLogResponse;
import com.maas.admin.adapter.web.dto.RoleResponse;
import com.maas.admin.adapter.web.dto.TenantResponse;
import com.maas.admin.adapter.web.dto.UserResponse;
import com.maas.admin.domain.entity.AdminUser;
import com.maas.admin.domain.entity.AuditLog;
import com.maas.admin.domain.entity.Role;
import com.maas.admin.domain.entity.Tenant;

/** 管理端 web 装配器。 */
public final class AdminWebAssembler {

    private AdminWebAssembler() {
    }

    /** 用户 → 视图。 */
    public static UserResponse toResponse(AdminUser user) {
        if (user == null) {
            return null;
        }
        return new UserResponse(user.getId(), user.getTenantId(), user.getUsername(),
                user.getDisplayName(), user.getEmail(), user.getDescription(), user.getStatus(),
                user.getIsPlatformAdmin(), user.getMustChangePassword(), user.getLastLoginAt(),
                user.getCreatedAt(), user.getRoles());
    }

    /** 审计日志 → 视图。 */
    public static AuditLogResponse toResponse(AuditLog log) {
        if (log == null) {
            return null;
        }
        return new AuditLogResponse(log.getId(), log.getTenantId(), log.getUserId(),
                log.getUsername(), log.getAction(), log.getResource(), log.getResourceId(),
                log.getDetailJson(), log.getIp(), log.getCreatedAt());
    }

    /** 租户 → 视图。 */
    public static TenantResponse toResponse(Tenant tenant) {
        if (tenant == null) {
            return null;
        }
        return new TenantResponse(tenant.getId(), tenant.getCode(), tenant.getDomain(), tenant.getName(),
                tenant.getStatus(), tenant.getDescription(), tenant.getQuotaJson(),
                tenant.getDefaultRole(), tenant.getCreatedAt(), tenant.getUpdatedAt());
    }

    /** 角色 → 视图。 */
    public static RoleResponse toResponse(Role role) {
        if (role == null) {
            return null;
        }
        return new RoleResponse(role.getId(), role.getTenantId(), role.getCode(), role.getName(),
                role.getDescription(), role.getIsSystem(), role.getPermissions(),
                role.getCreatedAt(), role.getUpdatedAt());
    }
}
