/*
 * AI-MaaS - AI Model as a Service Platform
 * Copyright (c) 2026 清如许 <solomonxu@163.com>
 * SPDX-License-Identifier: Apache-2.0
 */

package com.maas.image.domain.vo;

import java.time.OffsetDateTime;

/**
 * 构建事件视图。
 *
 * @param id        事件 ID
 * @param buildId   构建 ID
 * @param type      类型
 * @param payload   事件体 JSON
 * @param createdAt      时间
 * @param fromState      原状态（状态转换事件）
 * @param toState        目标状态
 * @param event          状态机事件名
 * @param operator       操作人（system/user）
 * @param sequenceNumber 单调序号（按 build_id，排序/游标）
 */
public record BuildEventView(Long id, Long buildId, String type, String payload, OffsetDateTime createdAt,
                             String fromState, String toState, String event, String operator,
                             Long sequenceNumber) {
}
