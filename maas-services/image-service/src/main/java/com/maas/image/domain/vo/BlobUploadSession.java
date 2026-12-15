/*
 * AI-MaaS - AI Model as a Service Platform
 * Copyright (c) 2026 清如许 <solomonxu@163.com>
 * SPDX-License-Identifier: Apache-2.0
 */

package com.maas.image.domain.vo;

import java.time.OffsetDateTime;

/**
 * OCI blob 分块上传会话（跨节点断点续传）。
 *
 * @param registry   目标 registry 基址
 * @param repository 目标仓库
 * @param digest     blob 摘要
 * @param location   上传 URL
 * @param offset     已上传字节偏移
 * @param updatedAt  更新时间
 */
public record BlobUploadSession(String registry, String repository, String digest, String location,
                                long offset, OffsetDateTime updatedAt) {
}
