/*
 * AI-MaaS - AI Model as a Service Platform
 * Copyright (c) 2026 清如许 <solomonxu@163.com>
 * SPDX-License-Identifier: Apache-2.0
 */

package com.maas.admin.adapter.web;

import com.maas.admin.adapter.web.dto.AuditLogResponse;
import com.maas.admin.app.service.AuditQueryService;
import com.maas.admin.domain.entity.AuditLog;
import com.maas.admin.domain.vo.RoleCodes;
import com.maas.common.core.result.PageResult;
import com.maas.common.core.result.Result;
import com.maas.common.web.security.RequireRole;
import com.maas.common.web.security.UserContext;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.tags.Tag;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

import java.util.List;

/**
 * 审计日志查询接口。
 *
 * <p>分层：adapter/web。</p>
 */
@Tag(name = "管理-审计日志")
@RestController
@RequestMapping("/api/v1/admin/audit-logs")
@RequireRole({RoleCodes.PLATFORM_ADMIN, RoleCodes.TENANT_ADMIN})
public class AdminAuditController {

    private final AuditQueryService auditQueryService;

    public AdminAuditController(AuditQueryService auditQueryService) {
        this.auditQueryService = auditQueryService;
    }

    /** 分页查询。 */
    @Operation(summary = "审计日志分页")
    @GetMapping
    public Result<PageResult<AuditLogResponse>> page(
            @RequestParam(required = false) Long tenantId,
            @RequestParam(required = false) String action,
            @RequestParam(required = false) String resource,
            @RequestParam(defaultValue = "1") long page,
            @RequestParam(defaultValue = "20") long size) {
        PageResult<AuditLog> result = auditQueryService.page(scopeTenant(tenantId), action,
                resource, page, size);
        List<AuditLogResponse> records = result.records().stream()
                .map(AdminWebAssembler::toResponse).toList();
        return Result.ok(PageResult.of(result.page(), result.size(), result.total(), records));
    }

    private long scopeTenant(Long tenantId) {
        if (UserContext.isPlatformAdmin()) {
            return tenantId == null ? 0L : tenantId;
        }
        Long own = UserContext.get() == null ? null : UserContext.get().getTenantId();
        return own == null ? 0L : own;
    }
}
