/*
 * AI-MaaS - AI Model as a Service Platform
 * Copyright (c) 2026 清如许 <solomonxu@163.com>
 * SPDX-License-Identifier: Apache-2.0
 */

package com.maas.training.domain.vo;

/**
 * 训练任务分页查询条件。
 *
 * @param keyword  任务名关键字（模糊），可空
 * @param method   训练方法，可空
 * @param status   状态，可空
 */
public record TrainingJobQuery(String keyword, TrainingMethod method, JobStatus status) {
}
