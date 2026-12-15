/*
 * AI-MaaS - AI Model as a Service Platform
 * Copyright (c) 2026 清如许 <solomonxu@163.com>
 * SPDX-License-Identifier: Apache-2.0
 */

package com.maas.admin.adapter.web;

import com.maas.admin.adapter.web.dto.AssignRolesRequest;
import com.maas.admin.adapter.web.dto.ResetPasswordRequest;
import com.maas.admin.adapter.web.dto.UserCreateRequest;
import com.maas.admin.adapter.web.dto.UserResponse;
import com.maas.admin.adapter.web.dto.UserUpdateRequest;
import com.maas.admin.app.dto.UserCreateCmd;
import com.maas.admin.app.dto.UserUpdateCmd;
import com.maas.admin.app.service.UserService;
import com.maas.admin.domain.entity.AdminUser;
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
 * 用户管理接口。
 *
 * <p>分层：adapter/web。要求 PLATFORM_ADMIN 或 TENANT_ADMIN。</p>
 */
@Tag(name = "管理-用户")
@RestController
@RequestMapping("/api/v1/admin/users")
@RequireRole({RoleCodes.PLATFORM_ADMIN, RoleCodes.TENANT_ADMIN})
public class AdminUserController {

    private final UserService userService;

    public AdminUserController(UserService userService) {
        this.userService = userService;
    }

    /** 分页查询。 */
    @Operation(summary = "用户分页")
    @GetMapping
    public Result<PageResult<UserResponse>> page(
            @RequestParam(required = false) Long tenantId,
            @RequestParam(required = false) String keyword,
            @RequestParam(defaultValue = "1") long page,
            @RequestParam(defaultValue = "20") long size) {
        PageResult<AdminUser> result = userService.page(tenantId, keyword, page, size);
        List<UserResponse> records = result.records().stream()
                .map(AdminWebAssembler::toResponse).toList();
        return Result.ok(PageResult.of(result.page(), result.size(), result.total(), records));
    }

    /** 用户详情。 */
    @Operation(summary = "用户详情")
    @GetMapping("/{id}")
    public Result<UserResponse> detail(@PathVariable Long id) {
        return Result.ok(AdminWebAssembler.toResponse(userService.detail(id)));
    }

    /** 创建用户。 */
    @Operation(summary = "创建用户")
    @PostMapping
    public Result<UserResponse> create(@Valid @RequestBody UserCreateRequest request) {
        AdminUser user = userService.create(new UserCreateCmd(request.tenantId(),
                request.username(), request.displayName(), request.email(), request.description(),
                request.password(), request.roles(), request.platformAdmin()));
        return Result.ok(AdminWebAssembler.toResponse(user));
    }

    /** 更新用户。 */
    @Operation(summary = "更新用户")
    @PutMapping("/{id}")
    public Result<UserResponse> update(@PathVariable Long id,
                                       @Valid @RequestBody UserUpdateRequest request) {
        AdminUser user = userService.update(id, new UserUpdateCmd(
                request.displayName(), request.email(), request.description(), request.status(),
                request.roles()));
        return Result.ok(AdminWebAssembler.toResponse(user));
    }

    /** 启用/禁用。 */
    @Operation(summary = "启用/禁用用户")
    @PutMapping("/{id}/status")
    public Result<UserResponse> setStatus(@PathVariable Long id, @RequestParam String status) {
        return Result.ok(AdminWebAssembler.toResponse(userService.setStatus(id, status)));
    }

    /** 删除（软删）。 */
    @Operation(summary = "删除用户")
    @DeleteMapping("/{id}")
    public Result<Void> delete(@PathVariable Long id) {
        userService.delete(id);
        return Result.ok();
    }

    /** 重置密码。 */
    @Operation(summary = "重置用户密码")
    @PostMapping("/{id}/reset-password")
    public Result<Void> resetPassword(@PathVariable Long id,
                                      @Valid @RequestBody ResetPasswordRequest request) {
        userService.resetPassword(id, request.newPassword());
        return Result.ok();
    }

    /** 分配角色。 */
    @Operation(summary = "分配用户角色")
    @PutMapping("/{id}/roles")
    public Result<UserResponse> assignRoles(@PathVariable Long id,
                                            @RequestBody AssignRolesRequest request) {
        AdminUser user = userService.assignRoles(id, request.roles());
        return Result.ok(AdminWebAssembler.toResponse(user));
    }
}
