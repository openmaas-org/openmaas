/*
 * AI-MaaS - AI Model as a Service Platform
 * Copyright (c) 2026 清如许 <solomonxu@163.com>
 * SPDX-License-Identifier: Apache-2.0
 */

package com.maas.serving.adapter.web;

import com.maas.common.core.result.Result;
import com.maas.common.web.security.RequirePermission;
import com.maas.serving.adapter.web.dto.InferenceModelAliasCreateRequest;
import com.maas.serving.adapter.web.dto.InferenceModelAliasResponse;
import com.maas.serving.adapter.web.dto.InferenceModelAliasUpdateRequest;
import com.maas.serving.app.service.InferenceModelAliasService;
import com.maas.serving.domain.entity.InferenceModelAlias;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.tags.Tag;
import jakarta.validation.Valid;
import org.springframework.web.bind.annotation.DeleteMapping;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PatchMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

import java.util.List;

/**
 * 逻辑模型别名管理接口。
 *
 * <p>分层：adapter/web。管理 OpenAI 入口 model 别名到端点/路由的映射。</p>
 */
@Tag(name = "逻辑模型别名", description = "OpenAI 兼容入口 model 别名管理")
@RestController
@RequestMapping("/api/v1/inference-model-aliases")
@RequirePermission(module = "inference", action = "read")
public class InferenceModelAliasController {

    private final InferenceModelAliasService aliasService;

    public InferenceModelAliasController(InferenceModelAliasService aliasService) {
        this.aliasService = aliasService;
    }

    /** 查询当前租户别名列表。 */
    @Operation(summary = "逻辑模型别名列表")
    @GetMapping
    public Result<List<InferenceModelAliasResponse>> list() {
        return Result.ok(aliasService.list().stream().map(InferenceModelAliasResponse::from).toList());
    }

    /** 创建逻辑模型别名。 */
    @Operation(summary = "创建逻辑模型别名")
    @RequirePermission(module = "inference", action = "create")
    @PostMapping
    public Result<InferenceModelAliasResponse> create(
            @Valid @RequestBody InferenceModelAliasCreateRequest request) {
        InferenceModelAlias alias = aliasService.create(request.alias(), request.targetType(),
                request.targetId(), request.description());
        return Result.ok(InferenceModelAliasResponse.from(alias));
    }

    /** 更新逻辑模型别名。 */
    @Operation(summary = "更新逻辑模型别名")
    @RequirePermission(module = "inference", action = "update")
    @PatchMapping("/{id}")
    public Result<InferenceModelAliasResponse> update(
            @PathVariable Long id,
            @Valid @RequestBody InferenceModelAliasUpdateRequest request) {
        return Result.ok(InferenceModelAliasResponse.from(aliasService.update(
                id, request.description(), request.enabled(), request.targetType(), request.targetId())));
    }

    /** 删除逻辑模型别名。 */
    @Operation(summary = "删除逻辑模型别名")
    @RequirePermission(module = "inference", action = "delete")
    @DeleteMapping("/{id}")
    public Result<Void> delete(@PathVariable Long id) {
        aliasService.delete(id);
        return Result.ok();
    }
}
