/*
 * AI-MaaS - AI Model as a Service Platform
 * Copyright (c) 2026 清如许 <solomonxu@163.com>
 * SPDX-License-Identifier: Apache-2.0
 */

package com.maas.dataset.domain.vo;

/** 数据版本发布状态。 */
public enum DatasetReleaseStatus {

    /** 草稿，不可被新任务引用。 */
    DRAFT("draft"),

    /** 已发布，可被消费方引用。 */
    RELEASED("released"),

    /** 已撤回，禁止新引用，保留历史。 */
    WITHDRAWN("withdrawn"),

    /** 已归档，默认隐藏。 */
    ARCHIVED("archived");

    private final String wire;

    DatasetReleaseStatus(String wire) {
        this.wire = wire;
    }

    /** wire 值。 */
    public String wire() {
        return wire;
    }

    /**
     * 由 wire 值解析（大小写不敏感）。
     *
     * @param value wire 值
     * @return 对应枚举
     * @throws IllegalArgumentException 未知取值
     */
    public static DatasetReleaseStatus fromWire(String value) {
        for (DatasetReleaseStatus status : values()) {
            if (status.wire.equalsIgnoreCase(value)) {
                return status;
            }
        }
        throw new IllegalArgumentException("unknown DatasetReleaseStatus: " + value);
    }
}
