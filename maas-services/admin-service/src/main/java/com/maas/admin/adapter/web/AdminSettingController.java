/*
 * AI-MaaS - AI Model as a Service Platform
 * Copyright (c) 2026 清如许 <solomonxu@163.com>
 * SPDX-License-Identifier: Apache-2.0
 */

package com.maas.admin.adapter.web;

import com.maas.admin.adapter.web.dto.SettingItemResponse;
import com.maas.admin.app.service.SystemSettingService;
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

import java.util.List;
import java.util.Map;

/**
 * 系统设置接口（镜像/存储/令牌等）。
 *
 * <p>分层：adapter/web。</p>
 */
@Tag(name = "管理-系统设置")
@RestController
@RequestMapping("/api/v1/admin/settings")
@RequireRole({RoleCodes.PLATFORM_ADMIN, RoleCodes.TENANT_ADMIN})
public class AdminSettingController {

    private final SystemSettingService settingService;

    public AdminSettingController(SystemSettingService settingService) {
        this.settingService = settingService;
    }

    /** 列出设置。 */
    @Operation(summary = "列出系统设置")
    @GetMapping
    public Result<List<SettingItemResponse>> list(@RequestParam(required = false) Long tenantId) {
        return Result.ok(settingService.list(scopeTenant(tenantId)).stream()
                .map(i -> new SettingItemResponse(i.key(), i.value(), i.hasValue(), i.encrypted()))
                .toList());
    }

    /** 更新设置（值空则跳过）。 */
    @Operation(summary = "更新系统设置")
    @PutMapping
    public Result<List<SettingItemResponse>> update(@RequestParam(required = false) Long tenantId,
                                                    @RequestBody Map<String, String> values) {
        return Result.ok(settingService.update(scopeTenant(tenantId), values).stream()
                .map(i -> new SettingItemResponse(i.key(), i.value(), i.hasValue(), i.encrypted()))
                .toList());
    }

    private long scopeTenant(Long tenantId) {
        if (UserContext.isPlatformAdmin()) {
            return tenantId == null ? 0L : tenantId;
        }
        Long own = UserContext.get() == null ? null : UserContext.get().getTenantId();
        return own == null ? 0L : own;
    }
}
