/*
 * AI-MaaS - AI Model as a Service Platform
 * Copyright (c) 2026 清如许 <solomonxu@163.com>
 * SPDX-License-Identifier: Apache-2.0
 */

package com.maas.admin.adapter.web;

import com.maas.admin.adapter.web.dto.RoleCreateRequest;
import com.maas.admin.adapter.web.dto.RoleResponse;
import com.maas.admin.adapter.web.dto.RoleUpdateRequest;
import com.maas.admin.app.service.RoleService;
import com.maas.admin.domain.entity.Role;
import com.maas.admin.domain.vo.RoleCodes;
import com.maas.common.core.result.Result;
import com.maas.common.web.security.RequireRole;
import com.maas.common.web.security.UserContext;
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
import java.util.Map;

/**
 * 角色管理与权限目录接口。
 *
 * <p>分层：adapter/web。</p>
 */
@Tag(name = "管理-角色")
@RestController
@RequestMapping("/api/v1/admin")
@RequireRole({RoleCodes.PLATFORM_ADMIN, RoleCodes.TENANT_ADMIN})
public class AdminRoleController {

    private final RoleService roleService;

    public AdminRoleController(RoleService roleService) {
        this.roleService = roleService;
    }

    /** 角色列表（内置 + 租户自定义）。 */
    @Operation(summary = "角色列表")
    @GetMapping("/roles")
    public Result<List<RoleResponse>> list(@RequestParam(defaultValue = "0") long tenantId) {
        return Result.ok(roleService.list(scopeTenant(tenantId)).stream()
                .map(AdminWebAssembler::toResponse).toList());
    }

    /** 角色详情。 */
    @Operation(summary = "角色详情")
    @GetMapping("/roles/{id}")
    public Result<RoleResponse> detail(@PathVariable Long id) {
        return Result.ok(AdminWebAssembler.toResponse(roleService.detail(id)));
    }

    /** 权限目录（模块 → 操作）。 */
    @Operation(summary = "权限目录")
    @GetMapping("/permissions")
    public Result<Map<String, List<String>>> permissions() {
        return Result.ok(roleService.catalog());
    }

    /** 创建自定义角色。 */
    @Operation(summary = "创建角色")
    @PostMapping("/roles")
    public Result<RoleResponse> create(@Valid @RequestBody RoleCreateRequest request) {
        Role role = roleService.create(scopeTenant(request.tenantId()), request.code(),
                request.name(), request.description(), request.permissions());
        return Result.ok(AdminWebAssembler.toResponse(role));
    }

    /** 更新角色。 */
    @Operation(summary = "更新角色")
    @PutMapping("/roles/{id}")
    public Result<RoleResponse> update(@PathVariable Long id,
                                       @Valid @RequestBody RoleUpdateRequest request) {
        return Result.ok(AdminWebAssembler.toResponse(roleService.update(id,
                request.name(), request.description(), request.permissions())));
    }

    /** 删除角色（系统内置不可删）。 */
    @Operation(summary = "删除角色")
    @DeleteMapping("/roles/{id}")
    public Result<Void> delete(@PathVariable Long id) {
        roleService.delete(id);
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
