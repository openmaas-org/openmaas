/*
 * AI-MaaS - AI Model as a Service Platform
 * Copyright (c) 2026 清如许 <solomonxu@163.com>
 * SPDX-License-Identifier: Apache-2.0
 */

package com.maas.scheduler.adapter.web;

import com.maas.common.core.result.Result;
import com.maas.common.core.tenant.TenantContext;
import com.maas.common.web.security.RequirePermission;
import com.maas.scheduler.adapter.web.dto.GpuBreakGlassRequest;
import com.maas.scheduler.adapter.web.dto.GpuResponses;
import com.maas.scheduler.app.service.GpuBreakGlassService;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.tags.Tag;
import jakarta.validation.Valid;
import org.springframework.web.bind.annotation.DeleteMapping;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

/**
 * GPU break-glass 管理：管理员限时启用静态预留预算。
 */
@Tag(name = "GPU break-glass", description = "管理员限时启用静态预留预算（最多 15 分钟）")
@RestController
@RequestMapping("/api/v1")
public class GpuBreakGlassController {

    private final GpuBreakGlassService service;

    public GpuBreakGlassController(GpuBreakGlassService service) {
        this.service = service;
    }

    /** 当前有效窗口。 */
    @Operation(summary = "查询 break-glass 窗口")
    @RequirePermission(module = "gpu", action = "read")
    @GetMapping("/gpu-break-glass")
    public Result<GpuResponses.BreakGlassView> active() {
        return Result.ok(service.active(TenantContext.getTenantId()));
    }

    /** 开启窗口。 */
    @Operation(summary = "开启 break-glass 窗口")
    @RequirePermission(module = "gpu", action = "update")
    @PostMapping("/gpu-break-glass")
    public Result<GpuResponses.BreakGlassView> open(
            @Valid @RequestBody GpuBreakGlassRequest request) {
        return Result.ok(service.open(request));
    }

    /** 提前关闭窗口。 */
    @Operation(summary = "关闭 break-glass 窗口")
    @RequirePermission(module = "gpu", action = "update")
    @DeleteMapping("/gpu-break-glass")
    public Result<Void> close(@RequestParam(defaultValue = "manual") String reason) {
        service.close(reason);
        return Result.ok();
    }
}
