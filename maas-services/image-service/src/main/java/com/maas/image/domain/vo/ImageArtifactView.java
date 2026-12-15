/*
 * AI-MaaS - AI Model as a Service Platform
 * Copyright (c) 2026 清如许 <solomonxu@163.com>
 * SPDX-License-Identifier: Apache-2.0
 */

package com.maas.image.domain.vo;

import java.time.OffsetDateTime;

/**
 * 镜像产物视图（含安全摘要）。
 *
 * @param id             产物 ID
 * @param buildId        构建 ID
 * @param repository     仓库
 * @param digest         摘要
 * @param sizeBytes      大小
 * @param builtAt        构建时间
 * @param signed         是否已签名
 * @param hasSbom        是否含 SBOM
 * @param componentCount SBOM 组件数
 * @param critical       严重漏洞数
 * @param high           高危漏洞数
 * @param medium         中危漏洞数
 * @param low            低危漏洞数
 */
public record ImageArtifactView(Long id, Long buildId, String repository, String digest, Long sizeBytes,
                                OffsetDateTime builtAt, boolean signed, boolean hasSbom, int componentCount,
                                int critical, int high, int medium, int low, String tag) {
}
