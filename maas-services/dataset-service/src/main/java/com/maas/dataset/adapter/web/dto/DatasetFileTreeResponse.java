/*
 * AI-MaaS - AI Model as a Service Platform
 * Copyright (c) 2026 清如许 <solomonxu@163.com>
 * SPDX-License-Identifier: Apache-2.0
 */

package com.maas.dataset.adapter.web.dto;

import io.swagger.v3.oas.annotations.media.Schema;

import java.util.List;

/**
 * 数据集目录树响应（层级浏览懒加载）。
 *
 * <p>分层：adapter/web。返回指定目录前缀下的直接子目录与文件。</p>
 */
@Schema(description = "数据集目录层级")
public record DatasetFileTreeResponse(
        @Schema(description = "当前目录前缀（相对存储根）") String prefix,
        @Schema(description = "子目录列表") List<DirEntry> dirs,
        @Schema(description = "文件列表") List<FileEntry> files) {

    /** 子目录项。 */
    @Schema(description = "子目录")
    public record DirEntry(
            @Schema(description = "显示名") String name,
            @Schema(description = "相对存储根的路径（以 / 结尾）") String path) {
    }

    /** 文件项。 */
    @Schema(description = "文件")
    public record FileEntry(
            @Schema(description = "显示名") String name,
            @Schema(description = "相对存储根的路径") String path,
            @Schema(description = "字节大小") long size,
            @Schema(description = "最后修改时间（ISO-8601，可空）") String modifiedAt) {
    }
}
