/*
 * AI-MaaS - AI Model as a Service Platform
 * Copyright (c) 2026 清如许 <solomonxu@163.com>
 * SPDX-License-Identifier: Apache-2.0
 */

package com.maas.eval.domain.vo;

/** 评测类型。 */
public enum EvalType {
    /** 自动评测。 */
    AUTO("auto"),
    /** 人工评测。 */
    HUMAN("human"),
    /** A/B 对比。 */
    AB("ab"),
    /** 回归。 */
    REGRESSION("regression");

    private final String wire;

    EvalType(String wire) {
        this.wire = wire;
    }

    public String wire() {
        return wire;
    }

    /** 由 wire 解析（大小写不敏感）。 */
    public static EvalType fromWire(String value) {
        for (EvalType type : values()) {
            if (type.wire.equalsIgnoreCase(value)) {
                return type;
            }
        }
        throw new IllegalArgumentException("unknown EvalType: " + value);
    }
}
