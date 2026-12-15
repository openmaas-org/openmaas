/*
 * AI-MaaS - AI Model as a Service Platform
 * Copyright (c) 2026 清如许 <solomonxu@163.com>
 * SPDX-License-Identifier: Apache-2.0
 */

package com.maas.eval.domain.vo;

/** 打分方法。 */
public enum EvalMethod {
    /** 归一化后精确匹配。 */
    EXACT("exact"),
    /** 期望答案包含于实际输出。 */
    CONTAINS("contains"),

    /** 选择题：取输出首个 A/B/C/D 字母比对。 */
    CHOICE("choice");

    private final String wire;

    EvalMethod(String wire) {
        this.wire = wire;
    }

    public String wire() {
        return wire;
    }

    /** 由 wire 解析（大小写不敏感）。 */
    public static EvalMethod fromWire(String value) {
        for (EvalMethod method : values()) {
            if (method.wire.equalsIgnoreCase(value)) {
                return method;
            }
        }
        throw new IllegalArgumentException("unknown EvalMethod: " + value);
    }
}
