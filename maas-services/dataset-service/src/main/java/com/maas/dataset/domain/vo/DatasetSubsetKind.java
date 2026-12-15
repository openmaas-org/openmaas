/*
 * AI-MaaS - AI Model as a Service Platform
 * Copyright (c) 2026 清如许 <solomonxu@163.com>
 * SPDX-License-Identifier: Apache-2.0
 */

package com.maas.dataset.domain.vo;

/** 数据集子集类型（train/val/test/custom）。 */
public enum DatasetSubsetKind {

    TRAIN("train"),
    VAL("val"),
    TEST("test"),
    CUSTOM("custom");

    private final String wire;

    DatasetSubsetKind(String wire) {
        this.wire = wire;
    }

    /** wire 值。 */
    public String wire() {
        return wire;
    }

    /** 由 wire 解析；未知返回 CUSTOM。 */
    public static DatasetSubsetKind fromWire(String value) {
        for (DatasetSubsetKind k : values()) {
            if (k.wire.equals(value)) {
                return k;
            }
        }
        return CUSTOM;
    }
}
