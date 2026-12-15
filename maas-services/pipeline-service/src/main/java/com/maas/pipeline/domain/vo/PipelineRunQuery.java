/*
 * AI-MaaS - AI Model as a Service Platform
 * Copyright (c) 2026 清如许 <solomonxu@163.com>
 * SPDX-License-Identifier: Apache-2.0
 */

package com.maas.pipeline.domain.vo;

import java.time.OffsetDateTime;

/**
 * 流水线运行分页查询条件。
 *
 * <p>分层：domain。</p>
 *
 * @param keyword 名称/运行 ID 关键字
 * @param status 状态
 * @param pathType 路径类型
 * @param createdFrom 创建时间起
 * @param createdTo 创建时间止
 * @param createdBy 创建人
 */
public record PipelineRunQuery(String keyword, PipelineRunStatus status,
                               PipelinePathType pathType,
                               OffsetDateTime createdFrom, OffsetDateTime createdTo,
                               Long createdBy) {
}
