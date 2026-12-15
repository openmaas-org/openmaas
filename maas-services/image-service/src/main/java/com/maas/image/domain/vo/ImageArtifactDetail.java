/*
 * AI-MaaS - AI Model as a Service Platform
 * Copyright (c) 2026 清如许 <solomonxu@163.com>
 * SPDX-License-Identifier: Apache-2.0
 */

package com.maas.image.domain.vo;

import java.time.OffsetDateTime;

/**
 * 镜像产物详情（含原始安全数据）。
 *
 * @param id         产物 ID
 * @param buildId    构建 ID
 * @param repository 仓库
 * @param digest     摘要
 * @param sizeBytes  大小
 * @param builtAt    构建时间
 * @param sbomJson   SBOM 原始 JSON
 * @param scanJson   漏洞扫描原始 JSON
 * @param signature  签名引用
 */
public record ImageArtifactDetail(Long id, Long buildId, String repository, String digest, Long sizeBytes,
                                  OffsetDateTime builtAt, String sbomJson, String scanJson, String signature, String tag) {
}
