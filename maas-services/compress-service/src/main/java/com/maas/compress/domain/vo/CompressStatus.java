/*
 * AI-MaaS - AI Model as a Service Platform
 * Copyright (c) 2026 清如许 <solomonxu@163.com>
 * SPDX-License-Identifier: Apache-2.0
 */

package com.maas.compress.domain.vo;

/** 压缩任务状态。 */
public enum CompressStatus {
    PENDING("pending"), QUEUED("queued"), RUNNING("running"),
    SUCCEEDED("succeeded"), FAILED("failed"), CANCELLED("cancelled");

    private final String wire;

    CompressStatus(String wire) {
        this.wire = wire;
    }

    public String wire() {
        return wire;
    }

    public boolean isTerminal() {
        return this == SUCCEEDED || this == FAILED || this == CANCELLED;
    }

    public static CompressStatus fromWire(String value) {
        for (CompressStatus s : values()) {
            if (s.wire.equalsIgnoreCase(value)) {
                return s;
            }
        }
        throw new IllegalArgumentException("unknown CompressStatus: " + value);
    }
}
