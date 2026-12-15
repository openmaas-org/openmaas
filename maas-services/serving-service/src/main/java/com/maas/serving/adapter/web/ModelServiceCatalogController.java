/*
 * AI-MaaS - AI Model as a Service Platform
 * Copyright (c) 2026 清如许 <solomonxu@163.com>
 * SPDX-License-Identifier: Apache-2.0
 */

package com.maas.serving.adapter.web;

import com.maas.common.core.result.Result;
import com.maas.serving.adapter.web.dto.ModelServiceResponse;
import com.maas.serving.app.service.ModelServiceCatalogService;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.tags.Tag;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

import java.util.List;
import java.util.Locale;

/**
 * 模型服务目录接口。
 *
 * <p>分层：adapter/web。P1 只读聚合推理端点与图片生成服务，不暴露内部 endpoint。</p>
 */
@Tag(name = "模型服务目录", description = "统一模型体验入口的服务元数据")
@RestController
@RequestMapping("/api/v1")
public class ModelServiceCatalogController {

    private final ModelServiceCatalogService catalogService;

    public ModelServiceCatalogController(ModelServiceCatalogService catalogService) {
        this.catalogService = catalogService;
    }

    /**
     * 查询当前租户模型服务列表。
     *
     * @return 服务元数据
     */
    @Operation(summary = "查询模型服务目录")
    @GetMapping("/model-services")
    public Result<List<ModelServiceResponse>> list(Locale locale) {
        return Result.ok(catalogService.list(locale));
    }
}
