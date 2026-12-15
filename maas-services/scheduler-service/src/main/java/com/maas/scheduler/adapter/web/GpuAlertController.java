/*
 * AI-MaaS - AI Model as a Service Platform
 * Copyright (c) 2026 清如许 <solomonxu@163.com>
 * SPDX-License-Identifier: Apache-2.0
 */

package com.maas.scheduler.adapter.web;

import com.maas.common.core.result.PageResult;
import com.maas.common.core.result.Result;
import com.maas.common.web.security.RequirePermission;
import com.maas.scheduler.adapter.web.dto.GpuAlertRuleRequest;
import com.maas.scheduler.app.service.GpuAlertService;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.tags.Tag;
import java.util.List;
import org.springframework.web.bind.annotation.DeleteMapping;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.PutMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

/** GPU 告警规则与事件接口。 */
@Tag(name = "GPU 告警", description = "GPU 阈值告警规则与事件")
@RestController
@RequestMapping("/api/v1")
public class GpuAlertController {

    private final GpuAlertService alertService;

    public GpuAlertController(GpuAlertService alertService) {
        this.alertService = alertService;
    }

    /** 规则列表。 */
    @Operation(summary = "GPU 告警规则列表")
    @RequirePermission(module = "gpu", action = "read")
    @GetMapping("/gpu-alert-rules")
    public Result<List<GpuAlertService.Rule>> rules() {
        return Result.ok(alertService.listRules());
    }

    /** 新建规则。 */
    @Operation(summary = "新建 GPU 告警规则")
    @RequirePermission(module = "gpu", action = "update")
    @PostMapping("/gpu-alert-rules")
    public Result<Void> create(@RequestBody GpuAlertRuleRequest req) {
        alertService.saveRule(null, toRule(req));
        return Result.ok();
    }

    /** 更新规则。 */
    @Operation(summary = "更新 GPU 告警规则")
    @RequirePermission(module = "gpu", action = "update")
    @PutMapping("/gpu-alert-rules/{id}")
    public Result<Void> update(@PathVariable Long id, @RequestBody GpuAlertRuleRequest req) {
        alertService.saveRule(id, toRule(req));
        return Result.ok();
    }

    /** 删除规则。 */
    @Operation(summary = "删除 GPU 告警规则")
    @RequirePermission(module = "gpu", action = "update")
    @DeleteMapping("/gpu-alert-rules/{id}")
    public Result<Void> delete(@PathVariable Long id) {
        alertService.deleteRule(id);
        return Result.ok();
    }

    /** 事件分页。 */
    @Operation(summary = "GPU 告警事件")
    @RequirePermission(module = "gpu", action = "read")
    @GetMapping("/gpu-alert-events")
    public Result<PageResult<GpuAlertService.Event>> events(
            @RequestParam(required = false) String status,
            @RequestParam(defaultValue = "1") int page,
            @RequestParam(defaultValue = "20") int size) {
        return Result.ok(alertService.listEvents(status, page, size));
    }

    private GpuAlertService.Rule toRule(GpuAlertRuleRequest req) {
        return new GpuAlertService.Rule(null, null, req.name(), req.metric(), req.operator(), req.threshold(),
                req.durationSeconds() == null ? 60 : req.durationSeconds(), req.severity(),
                req.channel() == null ? "webhook" : req.channel(), req.target(),
                req.scope() == null ? "all" : req.scope(), req.scopeNodeId(), req.scopeDeviceIndex(),
                req.enabled() == null || req.enabled(), null);
    }
}
