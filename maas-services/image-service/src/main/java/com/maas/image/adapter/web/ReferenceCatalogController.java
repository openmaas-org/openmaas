/*
 * AI-MaaS - AI Model as a Service Platform
 * Copyright (c) 2026 清如许 <solomonxu@163.com>
 * SPDX-License-Identifier: Apache-2.0
 */

package com.maas.image.adapter.web;

import com.maas.common.core.result.Result;
import com.maas.common.web.security.RequirePermission;
import com.maas.image.app.service.ReferenceCatalogService;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.tags.Tag;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

import java.util.List;

/** 可引用镜像目录接口。分层：adapter/web。 */
@Tag(name = "镜像引用目录")
@RestController
@RequestMapping("/api/v1/images/reference-catalog")
public class ReferenceCatalogController {

    private final ReferenceCatalogService service;

    public ReferenceCatalogController(ReferenceCatalogService service) {
        this.service = service;
    }

    @Operation(summary = "可引用镜像目录（基础镜像/产物/组件/flavor）")
    @RequirePermission(module = "image", action = "read")
    @GetMapping
    public Result<List<ReferenceCatalogService.Item>> list() {
        return Result.ok(service.list());
    }
}
