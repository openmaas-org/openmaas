/*
 * AI-MaaS - AI Model as a Service Platform
 * Copyright (c) 2026 清如许 <solomonxu@163.com>
 * SPDX-License-Identifier: Apache-2.0
 */

package com.maas.image.domain.vo;

/**
 * 构建产物视图（用于构建详情展示）。
 *
 * @param id            产物 ID
 * @param repository    仓库
 * @param digest        摘要
 * @param sizeBytes     大小
 * @param platformsJson 平台 JSON
 */
public record BuildArtifactView(Long id, String repository, String digest, Long sizeBytes, String platformsJson, String tag) {
}
