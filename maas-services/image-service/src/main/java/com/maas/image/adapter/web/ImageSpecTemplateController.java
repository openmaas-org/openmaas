/*
 * AI-MaaS - AI Model as a Service Platform
 * Copyright (c) 2026 清如许 <solomonxu@163.com>
 * SPDX-License-Identifier: Apache-2.0
 */

package com.maas.image.adapter.web;

import com.maas.common.core.result.Result;
import com.maas.common.web.security.RequirePermission;
import com.maas.image.app.service.SpecTemplateService;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.tags.Tag;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

import java.util.List;

/** 镜像规约模板库接口。分层：adapter/web。 */
@Tag(name = "镜像规约模板")
@RestController
@RequestMapping("/api/v1/images/spec-templates")
public class ImageSpecTemplateController {

    private final SpecTemplateService service;

    public ImageSpecTemplateController(SpecTemplateService service) {
        this.service = service;
    }

    @Operation(summary = "规约模板列表")
    @RequirePermission(module = "image", action = "read")
    @GetMapping
    public Result<List<SpecTemplateService.Item>> list() {
        return Result.ok(service.list());
    }
}
