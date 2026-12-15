/*
 * AI-MaaS - AI Model as a Service Platform
 * Copyright (c) 2026 清如许 <solomonxu@163.com>
 * SPDX-License-Identifier: Apache-2.0
 */

package com.maas.basemodel.adapter.web;

import com.maas.basemodel.adapter.web.dto.BaseModelMetaResponse;
import com.maas.basemodel.app.service.BaseModelQueryService;
import com.maas.common.core.result.Result;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.tags.Tag;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

/**
 * 基模内部接口（集群内网，供 node-service 估算调用）。
 *
 * <p>分层：adapter/web。网关不路由 {@code /internal/**}；仅内网直连，租户由 {@code X-Tenant-Id} 解析（F1）。</p>
 */
@Tag(name = "基模-内部")
@RestController
@RequestMapping("/internal/base-models")
public class InternalBaseModelController {

    private final BaseModelQueryService queryService;

    public InternalBaseModelController(BaseModelQueryService queryService) {
        this.queryService = queryService;
    }

    /**
     * 查询基模估算元数据（内部）。
     *
     * @param id 基模 ID
     * @return 估算所需字段
     */
    @Operation(summary = "查询基模估算元数据（内部）")
    @GetMapping("/{id}/meta")
    public Result<BaseModelMetaResponse> meta(@PathVariable Long id) {
        var view = queryService.detailWithLatest(id);
        var m = view.model();
        return Result.ok(new BaseModelMetaResponse(m.getId(), m.getName(), m.getParameterCount(),
                m.getContextLength(), m.getNumLayers(), m.getNumKvHeads(), m.getHeadDim(),
                m.getHiddenSize(), m.getQuantFormat(), m.getWeightFormat(), m.getSizeBytes()));
    }
}
