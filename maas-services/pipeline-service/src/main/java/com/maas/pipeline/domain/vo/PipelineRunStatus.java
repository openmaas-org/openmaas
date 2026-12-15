/*
 * AI-MaaS - AI Model as a Service Platform
 * Copyright (c) 2026 清如许 <solomonxu@163.com>
 * SPDX-License-Identifier: Apache-2.0
 */

package com.maas.pipeline.domain.vo;

/**
 * 流水线运行状态。
 *
 * <p>分层：domain。合法流转见 {@link com.maas.pipeline.domain.statemachine.PipelineRunStateMachine}。</p>
 */
public enum PipelineRunStatus {

    /** 草稿。 */
    DRAFT("DRAFT"),

    /** 已预检。 */
    PREFLIGHTED("PREFLIGHTED"),

    /** 已入队。 */
    QUEUED("QUEUED"),

    /** 执行中。 */
    RUNNING("RUNNING"),

    /** 成功。 */
    SUCCEEDED("SUCCEEDED"),

    /** 失败。 */
    FAILED("FAILED"),

    /** 已取消。 */
    CANCELLED("CANCELLED");

    private final String wire;

    PipelineRunStatus(String wire) {
        this.wire = wire;
    }

    /** wire 值。 */
    public String wire() {
        return wire;
    }

    /** 是否终态。 */
    public boolean isTerminal() {
        return this == SUCCEEDED || this == FAILED || this == CANCELLED;
    }

    /** 由 wire 值解析。 */
    public static PipelineRunStatus fromWire(String value) {
        for (PipelineRunStatus status : values()) {
            if (status.wire.equalsIgnoreCase(value)) {
                return status;
            }
        }
        throw new IllegalArgumentException("unknown PipelineRunStatus: " + value);
    }
}
