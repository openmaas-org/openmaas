/*
 * AI-MaaS - AI Model as a Service Platform
 * Copyright (c) 2026 清如许 <solomonxu@163.com>
 * SPDX-License-Identifier: Apache-2.0
 */

package com.maas.image.domain.repository;

import com.maas.common.core.result.PageResult;
import com.maas.image.domain.vo.BuildEventView;

/** 构建事件仓储（domain）。 */
public interface BuildTaskEventRepository {

    /** 追加事件。 */
    void append(Long buildId, String type, String payloadJson);

    /**
     * 追加状态转换审计（幂等 eventId + 单调 sequence）。
     *
     * @param buildId   构建 ID
     * @param fromState 原状态 wire
     * @param toState   目标状态 wire
     * @param event     事件名
     * @param operator  操作人（系统/用户）
     * @param detail    detail JSON
     * @param eventId   幂等键（可空）
     */
    void appendTransition(Long buildId, String fromState, String toState, String event,
                          String operator, String detail, String eventId);

    /** 分页查询（时间升序）。 */
    PageResult<BuildEventView> page(Long buildId, long page, long size);

    /** 游标查询：sequence_number > afterSequence，升序，最多 limit 条。 */
    java.util.List<BuildEventView> listAfter(Long buildId, long afterSequence, int limit);
}
