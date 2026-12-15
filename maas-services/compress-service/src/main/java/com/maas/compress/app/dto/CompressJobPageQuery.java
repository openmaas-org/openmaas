/*
 * AI-MaaS - AI Model as a Service Platform
 * Copyright (c) 2026 清如许 <solomonxu@163.com>
 * SPDX-License-Identifier: Apache-2.0
 */

package com.maas.compress.app.dto;

import com.maas.compress.domain.vo.CompressMethod;
import com.maas.compress.domain.vo.CompressStatus;

import java.time.LocalDate;

/**
 * 压缩任务分页查询。
 *
 * @param page    页码（从 1 起）
 * @param size    每页大小
 * @param keyword 名称关键字，可空
 * @param method  方法过滤，可空
 * @param status  状态过滤，可空
 */
public record CompressJobPageQuery(long page, long size, String keyword,
                                   CompressMethod method, CompressStatus status,
                                   LocalDate createdFrom, LocalDate createdTo) {
}
