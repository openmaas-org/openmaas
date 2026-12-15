/*
 * AI-MaaS - AI Model as a Service Platform
 * Copyright (c) 2026 清如许 <solomonxu@163.com>
 * SPDX-License-Identifier: Apache-2.0
 */

package com.maas.serving.adapter.web.dto;

import io.swagger.v3.oas.annotations.media.Schema;

import java.util.List;

/**
 * 推理端点能力响应。
 *
 * <p>分层：adapter/web。前端创建表单与过滤器以此为单一事实源。</p>
 */
@Schema(description = "推理端点能力")
public record InferenceCapabilityResponse(
        @Schema(description = "引擎能力列表") List<EngineCapability> engines,
        @Schema(description = "创建约束") Constraints constraints) {

    /**
     * 单引擎能力。
     *
     * @param engine         引擎 wire 名称
     * @param enabled        是否允许新建端点
     * @param artifactTypes  支持的制品类型
     * @param formats        支持的制品格式
     * @param streaming      流式能力：segmented/none
     * @param disabledReason 禁用原因
     */
    @Schema(description = "单引擎能力")
    public record EngineCapability(
            @Schema(description = "引擎 wire 名称") String engine,
            @Schema(description = "是否允许新建端点") boolean enabled,
            @Schema(description = "支持的制品类型") List<String> artifactTypes,
            @Schema(description = "支持的制品格式") List<String> formats,
            @Schema(description = "流式能力") String streaming,
            @Schema(description = "禁用原因") String disabledReason) {
    }

    /**
     * 创建约束。
     *
     * @param replicas         M0 副本数上限
     * @param deploymentTypes  支持的部署类型
     */
    @Schema(description = "创建约束")
    public record Constraints(
            @Schema(description = "M0 副本数上限") int replicas,
            @Schema(description = "支持的部署类型") List<String> deploymentTypes) {
    }
}
