/*
 * AI-MaaS - AI Model as a Service Platform
 * Copyright (c) 2026 清如许 <solomonxu@163.com>
 * SPDX-License-Identifier: Apache-2.0
 */

package com.maas.serving.adapter.web;

import com.maas.common.core.result.Result;
import com.maas.common.web.security.RequirePermission;
import com.maas.serving.adapter.web.dto.InferenceApiKeyCreateRequest;
import com.maas.serving.adapter.web.dto.InferenceApiKeyResponse;
import com.maas.serving.app.service.InferenceApiKeyService;
import com.maas.serving.domain.entity.InferenceApiKey;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.tags.Tag;
import jakarta.validation.Valid;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

import java.util.List;

/**
 * 租户级推理 API Key 管理接口。
 *
 * <p>分层：adapter/web。Key 用于 OpenAI 兼容入口认证；明文仅创建/轮换返回一次。</p>
 */
@Tag(name = "推理 API Key", description = "OpenAI 兼容入口的租户级 Key 管理")
@RestController
@RequestMapping("/api/v1/inference-api-keys")
@RequirePermission(module = "inference", action = "read")
public class InferenceApiKeyController {

    private final InferenceApiKeyService apiKeyService;

    public InferenceApiKeyController(InferenceApiKeyService apiKeyService) {
        this.apiKeyService = apiKeyService;
    }

    /** 查询当前租户推理 Key 列表。 */
    @Operation(summary = "推理 API Key 列表")
    @GetMapping
    public Result<List<InferenceApiKeyResponse>> list() {
        return Result.ok(apiKeyService.list().stream()
                .map(key -> response(key, null))
                .toList());
    }

    /** 创建租户级推理 Key。 */
    @Operation(summary = "创建推理 API Key", description = "明文仅本次返回")
    @RequirePermission(module = "inference", action = "create")
    @PostMapping
    public Result<InferenceApiKeyResponse> create(
            @Valid @RequestBody InferenceApiKeyCreateRequest request) {
        InferenceApiKeyService.KeyResult result = apiKeyService.create(
                request.name(), request.allowedModels(), request.expiresAt());
        return Result.ok(response(result.key(), result.apiKeyOnce()));
    }

    /** 轮换租户级推理 Key。 */
    @Operation(summary = "轮换推理 API Key", description = "旧 Key 立即失效；明文仅本次返回")
    @RequirePermission(module = "inference", action = "update")
    @PostMapping("/{id}/rotate")
    public Result<InferenceApiKeyResponse> rotate(@PathVariable Long id) {
        InferenceApiKeyService.KeyResult result = apiKeyService.rotate(id);
        return Result.ok(response(result.key(), result.apiKeyOnce()));
    }

    /** 撤销租户级推理 Key。 */
    @Operation(summary = "撤销推理 API Key")
    @RequirePermission(module = "inference", action = "update")
    @PostMapping("/{id}/revoke")
    public Result<InferenceApiKeyResponse> revoke(@PathVariable Long id) {
        return Result.ok(response(apiKeyService.revoke(id), null));
    }

    private InferenceApiKeyResponse response(InferenceApiKey key, String apiKeyOnce) {
        return InferenceApiKeyResponse.from(key, apiKeyService.allowedModels(key), apiKeyOnce);
    }
}
