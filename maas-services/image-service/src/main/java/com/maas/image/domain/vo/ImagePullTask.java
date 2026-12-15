/*
 * AI-MaaS - AI Model as a Service Platform
 * Copyright (c) 2026 清如许 <solomonxu@163.com>
 * SPDX-License-Identifier: Apache-2.0
 */

package com.maas.image.domain.vo;

import java.time.OffsetDateTime;

/**
 * 基础镜像拉取任务。
 *
 * @param id           主键
 * @param tenantId     租户
 * @param baseImageId  基础镜像 ID
 * @param batchId      批次 ID
 * @param status       状态（pending/running/succeeded/failed/cancelled）
 * @param totalBytes   总字节
 * @param doneBytes    已复制字节
 * @param errorMessage 错误
 * @param attempts     尝试次数
 * @param maxAttempts  最大尝试次数
 * @param retryAfter   下次可执行时间
 * @param createdAt    创建时间
 * @param startedAt    开始时间
 * @param finishedAt   完成时间
 */
public record ImagePullTask(Long id, Long tenantId, Long baseImageId, String batchId, String status,
                            long totalBytes, long doneBytes, String errorMessage, int attempts, int maxAttempts,
                            OffsetDateTime retryAfter, OffsetDateTime createdAt, OffsetDateTime startedAt,
                            OffsetDateTime finishedAt) {
}
