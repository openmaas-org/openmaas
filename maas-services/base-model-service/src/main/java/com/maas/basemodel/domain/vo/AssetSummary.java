/*
 * AI-MaaS - AI Model as a Service Platform
 * Copyright (c) 2026 清如许 <solomonxu@163.com>
 * SPDX-License-Identifier: Apache-2.0
 */

package com.maas.basemodel.domain.vo;

/**
 * 基模变体资产汇总（用于列表/详情展示与调度可用性判断）。
 *
 * <p>分层：domain。{@code total>0 且 schedulable==0} 表示该基模当前无可调度变体。</p>
 *
 * @param total         变体总数
 * @param schedulable   可调度数（ready，或 warn 且已 ack）
 * @param awaitingAck   待人工确认数（warn 未 ack）
 * @param blocked       已阻止数
 * @param quarantined   已隔离数
 */
public record AssetSummary(long total, long schedulable, long awaitingAck,
                           long blocked, long quarantined) {

    /** 空汇总（无变体）。 */
    public static AssetSummary empty() {
        return new AssetSummary(0, 0, 0, 0, 0);
    }

    /** 是否有变体但均不可调度。 */
    public boolean unavailable() {
        return total > 0 && schedulable == 0;
    }
}
