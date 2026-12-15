/*
 * AI-MaaS - AI Model as a Service Platform
 * Copyright (c) 2026 清如许 <solomonxu@163.com>
 * SPDX-License-Identifier: Apache-2.0
 */

package com.maas.admin.adapter.web;

import com.maas.admin.adapter.web.dto.TenantCreateRequest;
import com.maas.admin.adapter.web.dto.TenantResponse;
import com.maas.admin.adapter.web.dto.TenantUpdateRequest;
import com.maas.admin.app.dto.TenantCreateCmd;
import com.maas.admin.app.dto.TenantUpdateCmd;
import com.maas.admin.app.service.TenantService;
import com.maas.admin.domain.entity.Tenant;
import com.maas.admin.domain.vo.RoleCodes;
import com.maas.common.core.result.PageResult;
import com.maas.common.core.result.Result;
import com.maas.common.web.security.RequireRole;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.tags.Tag;
import jakarta.validation.Valid;
import org.springframework.web.bind.annotation.DeleteMapping;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.PutMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

import java.util.List;

/**
 * 租户管理接口（仅平台管理员）。
 *
 * <p>分层：adapter/web。</p>
 */
@Tag(name = "管理-租户")
@RestController
@RequestMapping("/api/v1/admin/tenants")
@RequireRole({RoleCodes.PLATFORM_ADMIN})
public class AdminTenantController {

    private final TenantService tenantService;

    public AdminTenantController(TenantService tenantService) {
        this.tenantService = tenantService;
    }

    /** 分页。 */
    @Operation(summary = "租户分页")
    @GetMapping
    public Result<PageResult<TenantResponse>> page(
            @RequestParam(required = false) String keyword,
            @RequestParam(required = false) String status,
            @RequestParam(defaultValue = "1") long page,
            @RequestParam(defaultValue = "20") long size) {
        PageResult<Tenant> result = tenantService.page(keyword, status, page, size);
        List<TenantResponse> records = result.records().stream()
                .map(AdminWebAssembler::toResponse).toList();
        return Result.ok(PageResult.of(result.page(), result.size(), result.total(), records));
    }

    /** 租户选项（平台/租户管理员均可用，用于前端选择器）。 */
    @Operation(summary = "租户选项")
    @RequireRole({RoleCodes.PLATFORM_ADMIN, RoleCodes.TENANT_ADMIN})
    @GetMapping("/options")
    public Result<List<TenantResponse>> options() {
        return Result.ok(tenantService.options().stream()
                .map(AdminWebAssembler::toResponse).toList());
    }

    /** 启用/禁用。 */
    @Operation(summary = "启用/禁用租户")
    @PutMapping("/{id}/status")
    public Result<TenantResponse> setStatus(@PathVariable Long id, @RequestParam String status) {
        return Result.ok(AdminWebAssembler.toResponse(tenantService.setStatus(id, status)));
    }

    /** 删除（软删）。 */
    @Operation(summary = "删除租户")
    @DeleteMapping("/{id}")
    public Result<Void> delete(@PathVariable Long id) {
        tenantService.delete(id);
        return Result.ok();
    }

    /** 详情。 */
    @Operation(summary = "租户详情")
    @GetMapping("/{id}")
    public Result<TenantResponse> detail(@PathVariable Long id) {
        return Result.ok(AdminWebAssembler.toResponse(tenantService.detail(id)));
    }

    /** 创建。 */
    @Operation(summary = "创建租户")
    @PostMapping
    public Result<TenantResponse> create(@Valid @RequestBody TenantCreateRequest request) {
        Tenant tenant = tenantService.create(new TenantCreateCmd(
                request.code(), request.domain(), request.name(), request.description(),
                request.quotaJson(), request.defaultRole()));
        return Result.ok(AdminWebAssembler.toResponse(tenant));
    }

    /** 更新。 */
    @Operation(summary = "更新租户")
    @PutMapping("/{id}")
    public Result<TenantResponse> update(@PathVariable Long id,
                                         @Valid @RequestBody TenantUpdateRequest request) {
        Tenant tenant = tenantService.update(id, new TenantUpdateCmd(
                request.name(), request.domain(), request.status(), request.quotaJson(),
                request.description(), request.defaultRole()));
        return Result.ok(AdminWebAssembler.toResponse(tenant));
    }
}
