/*
 * AI-MaaS - AI Model as a Service Platform
 * Copyright (c) 2026 清如许 <solomonxu@163.com>
 * SPDX-License-Identifier: Apache-2.0
 */

package com.maas.serving.domain.vo;

/**
 * 图像生成任务查询范围（生命周期视图）。
 *
 * <p>分层：domain。ACTIVE 只看未结束任务；RECENT 含活跃任务与最近 7 天终态任务；
 * ALL 返回全部历史。</p>
 */
public enum ImageGenTaskScope {
    ACTIVE("active"),
    RECENT("recent"),
    ALL("all"),
    HIDDEN("hidden"),
    FAVORITE("favorite");

    /** 最近视图保留终态任务的天数。 */
    public static final int RECENT_DAYS = 7;

    private final String wire;

    ImageGenTaskScope(String wire) {
        this.wire = wire;
    }

    /** wire 值（API）。 */
    public String wire() {
        return wire;
    }

    /** 从 wire 值解析；空值回退 recent。 */
    public static ImageGenTaskScope fromWire(String value) {
        if (value == null || value.isBlank()) {
            return RECENT;
        }
        for (ImageGenTaskScope scope : values()) {
            if (scope.wire.equalsIgnoreCase(value.trim())) {
                return scope;
            }
        }
        throw new IllegalArgumentException("非法图像生成任务范围: " + value);
    }
}
