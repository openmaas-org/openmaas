/*
 * AI-MaaS - AI Model as a Service Platform
 * Copyright (c) 2026 清如许 <solomonxu@163.com>
 * SPDX-License-Identifier: Apache-2.0
 */

package com.maas.image.domain.vo;

import java.util.Map;

/**
 * 基础镜像目录项（domain）。
 *
 * @param name        镜像名
 * @param digest      摘要
 * @param sizeBytes   大小
 * @param description 说明
 * @param labels      标签
 * @param source      来源
 * @param license     许可
 * @param lastUpdated 更新日期
 */
public record BaseImageCatalogItem(
        String name, String digest, Long sizeBytes, String description,
        Map<String, String> labels, String source, String license, String lastUpdated) {
}
