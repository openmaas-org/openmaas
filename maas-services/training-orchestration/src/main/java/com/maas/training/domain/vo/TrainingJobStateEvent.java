/*
 * AI-MaaS - AI Model as a Service Platform
 * Copyright (c) 2026 清如许 <solomonxu@163.com>
 * SPDX-License-Identifier: Apache-2.0
 */

package com.maas.training.domain.vo;

import java.time.OffsetDateTime;

/**
 * 训练任务状态事件（ADR-0009 P5）。分层：domain。
 *
 * @param id        事件 ID
 * @param jobId     任务 ID
 * @param fromState 源状态（可空）
 * @param toState   目标状态
 * @param reason    原因码
 * @param actor     触发者
 * @param attempt   重试次数
 * @param createdAt 发生时间
 */
public record TrainingJobStateEvent(
        Long id,
        Long jobId,
        String fromState,
        String toState,
        String reason,
        String actor,
        Integer attempt,
        OffsetDateTime createdAt) {
}
