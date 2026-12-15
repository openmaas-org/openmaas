/*
 * AI-MaaS - AI Model as a Service Platform
 * Copyright (c) 2026 清如许 <solomonxu@163.com>
 * SPDX-License-Identifier: Apache-2.0
 */

package com.maas.dataset.domain.vo;

/** 数据集子集状态：已定义 / 已物化。 */
public enum DatasetSubsetStatus {

    DEFINED("defined"),
    MATERIALIZED("materialized");

    private final String wire;

    DatasetSubsetStatus(String wire) {
        this.wire = wire;
    }

    /** wire 值。 */
    public String wire() {
        return wire;
    }

    /** 由 wire 解析；未知返回 DEFINED。 */
    public static DatasetSubsetStatus fromWire(String value) {
        for (DatasetSubsetStatus s : values()) {
            if (s.wire.equals(value)) {
                return s;
            }
        }
        return DEFINED;
    }
}
