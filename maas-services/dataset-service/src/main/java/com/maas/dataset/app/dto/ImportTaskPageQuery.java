/*
 * AI-MaaS - AI Model as a Service Platform
 * Copyright (c) 2026 清如许 <solomonxu@163.com>
 * SPDX-License-Identifier: Apache-2.0
 */

package com.maas.dataset.app.dto;

import com.maas.dataset.domain.vo.ImportStatus;

/**
 * 导入任务分页查询（app 层）。
 *
 * @param page   页码，1-based
 * @param size   每页条数
 * @param status 状态，可空
 */
public record ImportTaskPageQuery(long page, long size, ImportStatus status) {
}
