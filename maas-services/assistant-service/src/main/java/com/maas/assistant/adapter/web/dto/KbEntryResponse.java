/*
 * AI-MaaS - AI Model as a Service Platform
 * Copyright (c) 2026 清如许 <solomonxu@163.com>
 * SPDX-License-Identifier: Apache-2.0
 */

package com.maas.assistant.adapter.web.dto;

import io.swagger.v3.oas.annotations.media.Schema;

/** 知识条目视图。 */
@Schema(description = "知识条目视图")
public record KbEntryResponse(
        @Schema(description = "条目 ID") Long id,
        @Schema(description = "模块") String module,
        @Schema(description = "子模块") String subModule,
        @Schema(description = "短标识") String slug,
        @Schema(description = "标签 JSON") String tags,
        @Schema(description = "关联条目 JSON") String relatedIds,
        @Schema(description = "状态") String status,
        @Schema(description = "排序权重") Integer sortNo,
        @Schema(description = "语言") String locale,
        @Schema(description = "标题") String title,
        @Schema(description = "正文") String content) {
}
