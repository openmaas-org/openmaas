/*
 * AI-MaaS - AI Model as a Service Platform
 * Copyright (c) 2026 清如许 <solomonxu@163.com>
 * SPDX-License-Identifier: Apache-2.0
 */

package com.maas.admin.adapter.web;

import com.maas.admin.adapter.web.dto.OverviewResponse;
import com.maas.admin.app.service.OverviewService;
import com.maas.admin.domain.vo.RoleCodes;
import com.maas.common.core.result.Result;
import com.maas.common.web.security.RequireRole;
import com.maas.common.web.security.UserContext;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.tags.Tag;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

/**
 * 管理概览接口。
 *
 * <p>分层：adapter/web。</p>
 */
@Tag(name = "管理-概览")
@RestController
@RequestMapping("/api/v1/admin/overview")
@RequireRole({RoleCodes.PLATFORM_ADMIN, RoleCodes.TENANT_ADMIN})
public class AdminOverviewController {

    private final OverviewService overviewService;

    public AdminOverviewController(OverviewService overviewService) {
        this.overviewService = overviewService;
    }

    /** 概览统计。 */
    @Operation(summary = "管理概览")
    @GetMapping
    public Result<OverviewResponse> overview(@RequestParam(required = false) Long tenantId) {
        long scope = UserContext.isPlatformAdmin()
                ? (tenantId == null ? 0L : tenantId)
                : (UserContext.get() == null || UserContext.get().getTenantId() == null
                        ? 0L : UserContext.get().getTenantId());
        OverviewService.Overview o = overviewService.overview(scope);
        return Result.ok(new OverviewResponse(o.tenantCount(), o.userCount(), o.roleCount(),
                o.auditLast24h()));
    }
}
