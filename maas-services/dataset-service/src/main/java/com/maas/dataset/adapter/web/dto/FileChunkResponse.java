/*
 * AI-MaaS - AI Model as a Service Platform
 * Copyright (c) 2026 清如许 <solomonxu@163.com>
 * SPDX-License-Identifier: Apache-2.0
 */

package com.maas.dataset.adapter.web.dto;

import io.swagger.v3.oas.annotations.media.Schema;

/**
 * 文件分片响应（内容以 base64 承载，前端按需解码为文本或十六进制）。
 *
 * <p>分层：adapter/web。</p>
 */
@Schema(description = "文件分片")
public record FileChunkResponse(
        @Schema(description = "文件名") String name,
        @Schema(description = "完整对象路径") String path,
        @Schema(description = "文件总大小（字节）") long size,
        @Schema(description = "本片起始偏移") long offset,
        @Schema(description = "本片字节数") int length,
        @Schema(description = "是否已到末尾") boolean eof,
        @Schema(description = "是否二进制") boolean binary,
        @Schema(description = "本片内容（base64）") String base64) {
}
