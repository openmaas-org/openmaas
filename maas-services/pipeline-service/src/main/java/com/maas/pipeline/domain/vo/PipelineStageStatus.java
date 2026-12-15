/*
 * AI-MaaS - AI Model as a Service Platform
 * Copyright (c) 2026 清如许 <solomonxu@163.com>
 * SPDX-License-Identifier: Apache-2.0
 */

package com.maas.pipeline.domain.vo;

/**
 * 流水线阶段状态。
 *
 * <p>分层：domain。</p>
 */
public enum PipelineStageStatus {

    /** 等待执行。 */
    PENDING("PENDING"),

    /** 执行中。 */
    RUNNING("RUNNING"),

    /** 成功。 */
    SUCCEEDED("SUCCEEDED"),

    /** 失败。 */
    FAILED("FAILED"),

    /** 跳过。 */
    SKIPPED("SKIPPED"),

    /** 已取消。 */
    CANCELLED("CANCELLED");

    private final String wire;

    PipelineStageStatus(String wire) {
        this.wire = wire;
    }

    /** wire 值。 */
    public String wire() {
        return wire;
    }

    /** 是否终态。 */
    public boolean isTerminal() {
        return this == SUCCEEDED || this == SKIPPED || this == CANCELLED;
    }

    /** 由 wire 值解析。 */
    public static PipelineStageStatus fromWire(String value) {
        for (PipelineStageStatus status : values()) {
            if (status.wire.equalsIgnoreCase(value)) {
                return status;
            }
        }
        throw new IllegalArgumentException("unknown PipelineStageStatus: " + value);
    }
}
