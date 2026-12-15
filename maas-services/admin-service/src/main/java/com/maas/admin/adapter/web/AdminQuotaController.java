/*
 * AI-MaaS - AI Model as a Service Platform
 * Copyright (c) 2026 清如许 <solomonxu@163.com>
 * SPDX-License-Identifier: Apache-2.0
 */

package com.maas.admin.adapter.web;

import com.fasterxml.jackson.databind.JsonNode;
import com.maas.admin.app.dto.QuotaDefaults;
import com.maas.admin.app.service.QuotaService;
import com.maas.admin.domain.vo.RoleCodes;
import com.maas.common.core.result.Result;
import com.maas.common.web.security.RequireRole;
import com.maas.common.web.security.UserContext;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.tags.Tag;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PutMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

import java.util.Map;

/**
 * 租户配额接口。
 *
 * <p>分层：adapter/web。</p>
 */
@Tag(name = "管理-配额")
@RestController
@RequestMapping("/api/v1/admin/quota")
@RequireRole({RoleCodes.PLATFORM_ADMIN, RoleCodes.TENANT_ADMIN})
public class AdminQuotaController {

    private final QuotaService quotaService;

    public AdminQuotaController(QuotaService quotaService) {
        this.quotaService = quotaService;
    }

    /** 查询配额与本月用量占比。 */
    @Operation(summary = "查询配额")
    @GetMapping
    public Result<Map<String, Object>> get(@RequestParam(required = false) Long tenantId) {
        return Result.ok(quotaService.get(scopeTenant(tenantId)));
    }

    /** 默认配额（前端「重置默认」用；可由 system_setting 的 quota.default.* 配置）。 */
    @Operation(summary = "默认配额")
    @GetMapping("/defaults")
    public Result<QuotaDefaults> defaults() {
        return Result.ok(quotaService.defaults());
    }

    /** 保存配额。 */
    @Operation(summary = "保存配额")
    @PutMapping
    public Result<Map<String, Object>> update(@RequestParam(required = false) Long tenantId,
                                              @RequestBody JsonNode body) {
        return Result.ok(quotaService.update(scopeTenant(tenantId), body));
    }

    private long scopeTenant(Long tenantId) {
        if (UserContext.isPlatformAdmin()) {
            return tenantId == null ? 0L : tenantId;
        }
        Long own = UserContext.get() == null ? null : UserContext.get().getTenantId();
        return own == null ? 0L : own;
    }
}
