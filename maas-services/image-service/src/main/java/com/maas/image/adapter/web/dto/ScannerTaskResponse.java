/*
 * AI-MaaS - AI Model as a Service Platform
 * Copyright (c) 2026 清如许 <solomonxu@163.com>
 * SPDX-License-Identifier: Apache-2.0
 */

package com.maas.image.adapter.web.dto;

import java.time.OffsetDateTime;

/**
 * 扫描任务视图。
 *
 * @param id          任务 ID
 * @param subjectId   主体 ID
 * @param scanType    类型（sbom/full）
 * @param status      状态
 * @param nodeId      执行节点
 * @param error       错误
 * @param createdAt   创建时间
 * @param startedAt   开始时间
 * @param finishedAt  结束时间
 */
public record ScannerTaskResponse(Long id, Long subjectId, String scanType, String status, String nodeId,
                                       String error, OffsetDateTime createdAt, OffsetDateTime startedAt,
                                       OffsetDateTime finishedAt) {
}
