/*
 * AI-MaaS - AI Model as a Service Platform
 * Copyright (c) 2026 清如许 <solomonxu@163.com>
 * SPDX-License-Identifier: Apache-2.0
 */

package com.maas.basemodel.adapter.web.dto;

import io.swagger.v3.oas.annotations.media.Schema;

/**
 * 压缩包条目。
 *
 * @param path 条目路径
 * @param size 解压后大小（gzip 未知为 -1）
 * @param dir  是否目录
 */
@Schema(description = "压缩包条目")
public record ArchiveEntryResponse(
        @Schema(description = "条目路径") String path,
        @Schema(description = "大小") long size,
        @Schema(description = "是否目录") boolean dir) {
}
