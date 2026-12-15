/*
 * AI-MaaS - AI Model as a Service Platform
 * Copyright (c) 2026 清如许 <solomonxu@163.com>
 * SPDX-License-Identifier: Apache-2.0
 */

package com.maas.compress.domain.vo;

/** 目标量化。 */
public enum TargetQuant {
    INT4("int4"), INT8("int8"), FP16("fp16"), Q4_K_M("q4_k_m");

    private final String wire;

    TargetQuant(String wire) {
        this.wire = wire;
    }

    public String wire() {
        return wire;
    }

    public static TargetQuant fromWire(String value) {
        for (TargetQuant q : values()) {
            if (q.wire.equalsIgnoreCase(value)) {
                return q;
            }
        }
        throw new IllegalArgumentException("unknown TargetQuant: " + value);
    }
}
