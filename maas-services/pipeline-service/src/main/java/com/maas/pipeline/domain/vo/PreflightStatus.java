/*
 * AI-MaaS - AI Model as a Service Platform
 * Copyright (c) 2026 清如许 <solomonxu@163.com>
 * SPDX-License-Identifier: Apache-2.0
 */

package com.maas.pipeline.domain.vo;

/**
 * 预检结论。
 *
 * <p>分层：domain。BLOCK 禁止启动，WARN 需要显式确认。</p>
 */
public enum PreflightStatus {

    /** 通过。 */
    PASS("PASS"),

    /** 警告。 */
    WARN("WARN"),

    /** 阻断。 */
    BLOCK("BLOCK");

    private final String wire;

    PreflightStatus(String wire) {
        this.wire = wire;
    }

    /** wire 值。 */
    public String wire() {
        return wire;
    }

    /** 由 wire 值解析。 */
    public static PreflightStatus fromWire(String value) {
        for (PreflightStatus status : values()) {
            if (status.wire.equalsIgnoreCase(value)) {
                return status;
            }
        }
        throw new IllegalArgumentException("unknown PreflightStatus: " + value);
    }
}
