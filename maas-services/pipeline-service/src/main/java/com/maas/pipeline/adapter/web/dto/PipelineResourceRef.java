/*
 * AI-MaaS - AI Model as a Service Platform
 * Copyright (c) 2026 清如许 <solomonxu@163.com>
 * SPDX-License-Identifier: Apache-2.0
 */

package com.maas.pipeline.adapter.web.dto;

import io.swagger.v3.oas.annotations.media.Schema;

/**
 * 运行关联资源摘要。
 *
 * <p>分层：adapter/web。用于详情页名称优先展示，解析失败不阻断运行详情。</p>
 */
@Schema(description = "流水线关联资源")
public record PipelineResourceRef(
        @Schema(description = "资源类型") String kind,
        @Schema(description = "资源 ID") String id,
        @Schema(description = "名称") String name,
        @Schema(description = "状态") String status,
        @Schema(description = "前端详情链接") String link,
        @Schema(description = "是否可访问") Boolean available) {
}
