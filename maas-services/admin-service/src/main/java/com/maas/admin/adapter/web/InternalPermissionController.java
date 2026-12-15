/*
 * AI-MaaS - AI Model as a Service Platform
 * Copyright (c) 2026 清如许 <solomonxu@163.com>
 * SPDX-License-Identifier: Apache-2.0
 */

package com.maas.admin.adapter.web;

import com.maas.admin.app.service.RoleService;
import com.maas.common.core.result.Result;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.tags.Tag;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

import java.util.Map;

/**
 * 内部权限接口（供网关解析角色权限与拦截开关）。
 *
 * <p>分层：adapter/web。仅集群内访问。</p>
 */
@Tag(name = "内部-权限")
@RestController
@RequestMapping("/internal/admin/permissions")
public class InternalPermissionController {

    private final RoleService roleService;

    public InternalPermissionController(RoleService roleService) {
        this.roleService = roleService;
    }

    /** 生效权限：{enabled, permissions}。 */
    @Operation(summary = "角色生效权限")
    @GetMapping
    public Result<Map<String, Object>> effective(@RequestParam long tenantId,
                                                 @RequestParam String role) {
        return Result.ok(roleService.effectivePermissions(tenantId, role));
    }
}
