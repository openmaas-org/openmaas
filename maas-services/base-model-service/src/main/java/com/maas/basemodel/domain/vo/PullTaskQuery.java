/*
 * AI-MaaS - AI Model as a Service Platform
 * Copyright (c) 2026 清如许 <solomonxu@163.com>
 * SPDX-License-Identifier: Apache-2.0
 */

package com.maas.basemodel.domain.vo;

/**
 * 拉取任务分页查询条件（领域值对象）。
 *
 * @param status  任务状态，可空
 * @param keyword 关键字（任务 ID 或仓库 ID），可空
 * @param source  来源（hf/modelscope），可空
 */
public record PullTaskQuery(PullStatus status, String keyword, String source) {
}
