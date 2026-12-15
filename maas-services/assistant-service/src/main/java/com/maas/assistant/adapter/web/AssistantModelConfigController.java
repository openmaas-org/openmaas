/*
 * AI-MaaS - AI Model as a Service Platform
 * Copyright (c) 2026 清如许 <solomonxu@163.com>
 * SPDX-License-Identifier: Apache-2.0
 */

package com.maas.assistant.adapter.web;

import com.maas.assistant.adapter.web.dto.ModelConfigRequest;
import com.maas.assistant.adapter.web.dto.ModelConfigResponse;
import com.maas.assistant.app.service.ModelConfigService;
import com.maas.common.core.result.Result;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.tags.Tag;
import jakarta.validation.Valid;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PutMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

/**
 * 智伴模型配置接口。
 *
 * <p>分层：adapter/web。系统级（tenant=0）与租户级配置统一入口；响应不含明文密钥。</p>
 */
@Tag(name = "智伴-模型配置")
@RestController
@RequestMapping("/api/v1/assistant")
public class AssistantModelConfigController {

    private final ModelConfigService modelConfigService;

    public AssistantModelConfigController(ModelConfigService modelConfigService) {
        this.modelConfigService = modelConfigService;
    }

    /**
     * 查询生效模型配置（租户覆盖 → 系统默认 → 内置默认）。
     *
     * @param provider 提供方标识，可空
     * @return 配置视图
     */
    @Operation(summary = "查询智伴模型配置")
    @GetMapping("/model-config")
    public Result<ModelConfigResponse> get(
            @RequestParam(required = false) String provider) {
        return Result.ok(modelConfigService.effective(provider));
    }

    /**
     * 保存模型配置（当前租户）。
     *
     * @param request 保存请求
     * @return 保存后的生效配置
     */
    @Operation(summary = "保存智伴模型配置")
    @PutMapping("/model-config")
    public Result<ModelConfigResponse> save(@Valid @RequestBody ModelConfigRequest request) {
        return Result.ok(modelConfigService.save(request));
    }
}
