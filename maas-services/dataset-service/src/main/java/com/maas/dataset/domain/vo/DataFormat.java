/*
 * AI-MaaS - AI Model as a Service Platform
 * Copyright (c) 2026 清如许 <solomonxu@163.com>
 * SPDX-License-Identifier: Apache-2.0
 */

package com.maas.dataset.domain.vo;

/**
 * 数据集文件格式。
 *
 * <p>分层：domain。JSONL/CSV/PARQUET。</p>
 */
public enum DataFormat {

    /** JSON Lines。 */
    JSONL("jsonl"),

    /** CSV。 */
    CSV("csv"),

    /** Parquet。 */
    PARQUET("parquet");

    private final String wire;

    DataFormat(String wire) {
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
    public static DataFormat fromWire(String value) {
        for (DataFormat format : values()) {
            if (format.wire.equalsIgnoreCase(value)) {
                return format;
            }
        }
        throw new IllegalArgumentException("unknown DataFormat: " + value);
    }
}
