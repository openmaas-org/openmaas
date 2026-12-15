/*
 * AI-MaaS - AI Model as a Service Platform
 * Copyright (c) 2026 清如许 <solomonxu@163.com>
 * SPDX-License-Identifier: Apache-2.0
 */

package com.maas.dataset.domain.vo;

/** 数据集子集划分策略。 */
public enum DatasetSubsetStrategy {

    RATIO("ratio"),
    DIRECTORY("directory"),
    MANUAL("manual");

    private final String wire;

    DatasetSubsetStrategy(String wire) {
        this.wire = wire;
    }

    /** wire 值。 */
    public String wire() {
        return wire;
    }

    /** 由 wire 解析；未知抛异常。 */
    public static DatasetSubsetStrategy fromWire(String value) {
        for (DatasetSubsetStrategy s : values()) {
            if (s.wire.equals(value)) {
                return s;
            }
        }
        throw new IllegalArgumentException("unknown DatasetSubsetStrategy: " + value);
    }
}
