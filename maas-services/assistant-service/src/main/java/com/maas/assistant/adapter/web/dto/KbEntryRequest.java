/*
 * AI-MaaS - AI Model as a Service Platform
 * Copyright (c) 2026 清如许 <solomonxu@163.com>
 * SPDX-License-Identifier: Apache-2.0
 */

package com.maas.assistant.adapter.web.dto;

import io.swagger.v3.oas.annotations.media.Schema;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.Size;

import java.util.List;

/** 知识条目新建/更新请求。 */
@Schema(description = "知识条目请求")
public record KbEntryRequest(
        @Schema(description = "模块") @NotBlank @Size(max = 32) String module,
        @Schema(description = "子模块") @NotBlank @Size(max = 64) String subModule,
        @Schema(description = "短标识") @NotBlank @Size(max = 64) String slug,
        @Schema(description = "标签") List<String> tags,
        @Schema(description = "关联条目 ID") List<Long> relatedIds,
        @Schema(description = "状态：active/archived") @Size(max = 16) String status,
        @Schema(description = "排序权重") Integer sortNo,
        @Schema(description = "正文语言") @Size(max = 16) String locale,
        @Schema(description = "标题；更新时与 content 同时提供才改正文") @Size(max = 255) String title,
        @Schema(description = "正文") String content) {
}
