/*
 * AI-MaaS - AI Model as a Service Platform
 * Copyright (c) 2026 清如许 <solomonxu@163.com>
 * SPDX-License-Identifier: Apache-2.0
 */

package com.maas.eval.domain.vo;

/** 评测任务状态。 */
public enum EvalStatus {
    /** 待执行。 */
    PENDING("pending"),
    /** 执行中。 */
    RUNNING("running"),
    /** 成功。 */
    SUCCEEDED("succeeded"),
    /** 失败。 */
    FAILED("failed"),
    /** 取消。 */
    CANCELLED("cancelled");

    private final String wire;

    EvalStatus(String wire) {
        this.wire = wire;
    }

    public String wire() {
        return wire;
    }

    /** 是否终态。 */
    public boolean isTerminal() {
        return this == SUCCEEDED || this == FAILED || this == CANCELLED;
    }

    /** 由 wire 解析。 */
    public static EvalStatus fromWire(String value) {
        for (EvalStatus status : values()) {
            if (status.wire.equalsIgnoreCase(value)) {
                return status;
            }
        }
        throw new IllegalArgumentException("unknown EvalStatus: " + value);
    }
}
