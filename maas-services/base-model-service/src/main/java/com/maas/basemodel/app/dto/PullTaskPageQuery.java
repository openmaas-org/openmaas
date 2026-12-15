/*
 * AI-MaaS - AI Model as a Service Platform
 * Copyright (c) 2026 清如许 <solomonxu@163.com>
 * SPDX-License-Identifier: Apache-2.0
 */

package com.maas.basemodel.app.dto;

import com.maas.basemodel.domain.vo.PullStatus;

/**
 * 拉取任务分页查询（app 层）。
 *
 * @param page    页码，1-based
 * @param size    每页条数
 * @param status  任务状态
 * @param keyword 关键字（任务 ID / 仓库 ID），可空
 * @param source  来源（hf/modelscope），可空
 */
public record PullTaskPageQuery(
        long page,
        long size,
        PullStatus status,
        String keyword,
        String source) {
}
