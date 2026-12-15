/*
 * AI-MaaS - AI Model as a Service Platform
 * Copyright (c) 2026 清如许 <solomonxu@163.com>
 * SPDX-License-Identifier: Apache-2.0
 */

package com.maas.common.core.result;

import java.util.List;

/**
 * 统一分页结果。
 *
 * <p>分层：common-core。页码统一从 1 开始，与 MyBatis-Plus {@code Page.current} 一致。</p>
 *
 * @param page    当前页，从 1 开始
 * @param size    每页条数
 * @param total   总记录数
 * @param records 当前页数据
 * @param <T>     记录类型
 */
public record PageResult<T>(long page, long size, long total, List<T> records) {

    /**
     * 构造分页结果。
     *
     * @param page    当前页（1-based）
     * @param size    每页条数
     * @param total   总记录数
     * @param records 当前页数据，null 视为空列表
     * @return 分页结果
     */
    public static <T> PageResult<T> of(long page, long size, long total, List<T> records) {
        return new PageResult<>(page, size, total, records == null ? List.of() : records);
    }
}
