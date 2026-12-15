/*
 * AI-MaaS - AI Model as a Service Platform
 * Copyright (c) 2026 清如许 <solomonxu@163.com>
 * SPDX-License-Identifier: Apache-2.0
 */

package com.maas.image.adapter.web;

import com.maas.common.core.result.Result;
import com.maas.common.web.security.RequirePermission;
import com.maas.image.adapter.web.dto.ScannerTaskResponse;
import com.maas.image.app.service.ScannerService;
import com.maas.image.domain.vo.ScannerTask;
import io.swagger.v3.oas.annotations.Operation;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

import java.util.List;
import java.util.Map;

/** 镜像扫描任务治理：队列查看 / 取消 / 重排 / 全局暂停。 */
@RestController
@RequestMapping("/api/v1/images/scanner-tasks")
public class ScannerTaskController {

    private final ScannerService contentScanService;

    public ScannerTaskController(ScannerService contentScanService) {
        this.contentScanService = contentScanService;
    }

    @Operation(summary = "扫描任务队列")
    @RequirePermission(module = "image", action = "read")
    @GetMapping
    public Result<List<ScannerTaskResponse>> list(@RequestParam(required = false) String status,
                                                       @RequestParam(defaultValue = "100") int limit) {
        List<ScannerTaskResponse> out = contentScanService.jobs(status, limit).stream()
                .map(ScannerTaskController::toResponse).toList();
        return Result.ok(out);
    }

    @Operation(summary = "暂停/恢复扫描派发")
    @RequirePermission(module = "image", action = "update")
    @PostMapping("/pause")
    public Result<Map<String, Object>> pause(@RequestBody Map<String, Object> body) {
        boolean paused = Boolean.TRUE.equals(body.get("paused"));
        contentScanService.setPaused(paused);
        return Result.ok(Map.of("paused", paused));
    }

    @Operation(summary = "取消扫描任务")
    @RequirePermission(module = "image", action = "update")
    @PostMapping("/{id}/cancel")
    public Result<Void> cancel(@PathVariable Long id) {
        contentScanService.cancel(id);
        return Result.ok();
    }

    @Operation(summary = "重排扫描任务")
    @RequirePermission(module = "image", action = "update")
    @PostMapping("/{id}/retry")
    public Result<Void> retry(@PathVariable Long id) {
        contentScanService.retry(id);
        return Result.ok();
    }

    private static ScannerTaskResponse toResponse(ScannerTask t) {
        return new ScannerTaskResponse(t.id(), t.subjectId(), t.scanType(), t.status(), t.nodeId(),
                t.errorMessage(), t.createdAt(), t.startedAt(), t.finishedAt());
    }
}
