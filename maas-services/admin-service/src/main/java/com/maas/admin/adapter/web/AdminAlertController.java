/*
 * AI-MaaS - AI Model as a Service Platform
 * Copyright (c) 2026 清如许 <solomonxu@163.com>
 * SPDX-License-Identifier: Apache-2.0
 */

package com.maas.admin.adapter.web;

import com.maas.admin.app.service.AlertService;
import com.maas.admin.domain.entity.AlertEvent;
import com.maas.admin.domain.vo.RoleCodes;
import com.maas.common.core.result.Result;
import com.maas.common.web.security.RequireRole;
import com.maas.common.web.security.UserContext;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.tags.Tag;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

import java.util.List;

/**
 * 配额告警接口。
 *
 * <p>分层：adapter/web。</p>
 */
@Tag(name = "管理-告警")
@RestController
@RequestMapping("/api/v1/admin/alerts")
@RequireRole({RoleCodes.PLATFORM_ADMIN, RoleCodes.TENANT_ADMIN})
public class AdminAlertController {

    private final AlertService alertService;

    public AdminAlertController(AlertService alertService) {
        this.alertService = alertService;
    }

    /** 告警列表。 */
    @Operation(summary = "告警列表")
    @GetMapping
    public Result<List<AlertEvent>> list(@RequestParam(required = false) Long tenantId,
                                         @RequestParam(defaultValue = "false") boolean unack) {
        return Result.ok(alertService.list(scopeTenant(tenantId), unack));
    }

    /** 确认告警。 */
    @Operation(summary = "确认告警")
    @PostMapping("/{id}/ack")
    public Result<Void> acknowledge(@PathVariable Long id) {
        alertService.acknowledge(id);
        return Result.ok();
    }

    private long scopeTenant(Long tenantId) {
        if (UserContext.isPlatformAdmin()) {
            return tenantId == null ? 0L : tenantId;
        }
        Long own = UserContext.get() == null ? null : UserContext.get().getTenantId();
        return own == null ? 0L : own;
    }
}
