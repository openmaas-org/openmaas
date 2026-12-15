/*
 * AI-MaaS - AI Model as a Service Platform
 * Copyright (c) 2026 清如许 <solomonxu@163.com>
 * SPDX-License-Identifier: Apache-2.0
 */

package com.maas.image.adapter.web;

import com.maas.common.core.result.Result;
import com.maas.common.web.security.RequirePermission;
import com.maas.image.app.service.ImageFanoutService;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.tags.Tag;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

import java.util.List;
import java.util.Map;

/** 底座扇出重建接口（M2-c）。 */
@Tag(name = "镜像扇出重建")
@RestController
@RequestMapping("/api/v1/images/fanout")
public class ImageFanoutController {

    private final ImageFanoutService fanoutService;

    public ImageFanoutController(ImageFanoutService fanoutService) {
        this.fanoutService = fanoutService;
    }

    /** 依赖清单（治理查看）。 */
    @Operation(summary = "底座依赖清单")
    @RequirePermission(module = "image", action = "read")
    @GetMapping("/dependents")
    public Result<List<Map<String, Object>>> dependents(@RequestParam String repository) {
        return Result.ok(fanoutService.dependents(repository));
    }

    /** 扇出计划（dryRun=true 默认不执行）。 */
    @Operation(summary = "底座扇出计划/执行")
    @RequirePermission(module = "image", action = "create")
    @PostMapping
    public Result<Map<String, Object>> fanout(@RequestBody Map<String, Object> body) {
        String repository = body == null ? null : String.valueOf(body.get("repository"));
        boolean dryRun = body == null || !Boolean.FALSE.equals(body.get("dryRun"));
        if (dryRun) {
            return Result.ok(fanoutService.plan(repository));
        }
        return Result.ok(fanoutService.execute(repository, false));
    }
}
