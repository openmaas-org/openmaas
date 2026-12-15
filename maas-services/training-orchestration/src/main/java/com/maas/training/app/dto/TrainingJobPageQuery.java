/*
 * AI-MaaS - AI Model as a Service Platform
 * Copyright (c) 2026 清如许 <solomonxu@163.com>
 * SPDX-License-Identifier: Apache-2.0
 */

package com.maas.training.app.dto;

import com.maas.training.domain.vo.JobStatus;
import com.maas.training.domain.vo.TrainingMethod;

import java.util.List;

/**
 * 训练任务分页查询（app 层）。
 *
 * @param page    页码，1-based
 * @param size    每页条数
 * @param keyword 任务名关键字
 * @param method  训练方法
 * @param status  状态（单值）
 * @param statuses 状态集合（分组）
 */
public record TrainingJobPageQuery(long page, long size, String keyword,
                                   TrainingMethod method, JobStatus status, List<JobStatus> statuses) {
}
