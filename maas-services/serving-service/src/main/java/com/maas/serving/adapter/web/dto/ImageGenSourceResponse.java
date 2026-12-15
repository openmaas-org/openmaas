/*
 * AI-MaaS - AI Model as a Service Platform
 * Copyright (c) 2026 清如许 <solomonxu@163.com>
 * SPDX-License-Identifier: Apache-2.0
 */

package com.maas.serving.adapter.web.dto;

import com.maas.serving.domain.entity.ImageGenTaskSource;
import io.swagger.v3.oas.annotations.media.Schema;

import java.time.OffsetDateTime;

/** 图像生成来源对照图响应。 */
@Schema(description = "图像生成来源与来源对照图")
public record ImageGenSourceResponse(
        @Schema(description = "来源 URL") String sourceUrl,
        @Schema(description = "来源域名") String sourceDomain,
        @Schema(description = "来源标题") String sourceTitle,
        @Schema(description = "来源对照图状态") String comparisonStatus,
        @Schema(description = "失败原因") String errorMessage,
        @Schema(description = "来源对照图宽度") Integer comparisonWidth,
        @Schema(description = "来源对照图高度") Integer comparisonHeight,
        @Schema(description = "来源对照图大小") Long comparisonSizeBytes,
        @Schema(description = "来源对照图导入完成时间") OffsetDateTime comparisonFetchedAt) {

    /** 领域对象转响应。 */
    public static ImageGenSourceResponse from(ImageGenTaskSource source) {
        if (source == null) {
            return new ImageGenSourceResponse(null, null, null,
                    ImageGenTaskSource.STATUS_NONE, null, null, null, null, null);
        }
        return new ImageGenSourceResponse(source.getSourceUrl(), source.getSourceDomain(),
                source.getSourceTitle(), source.getComparisonStatus(), source.getErrorMessage(),
                source.getComparisonWidth(), source.getComparisonHeight(),
                source.getComparisonSizeBytes(), source.getComparisonFetchedAt());
    }
}
