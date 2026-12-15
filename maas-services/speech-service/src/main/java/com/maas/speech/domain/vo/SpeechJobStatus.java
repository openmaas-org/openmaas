/*
 * AI-MaaS - AI Model as a Service Platform
 * Copyright (c) 2026 清如许 <solomonxu@163.com>
 * SPDX-License-Identifier: Apache-2.0
 */

package com.maas.speech.domain.vo;

/** 语音任务状态。 */
public enum SpeechJobStatus {
    /** 等待调度。 */
    QUEUED("queued"),
    /** worker 执行中。 */
    RUNNING("running"),
    /** 成功。 */
    SUCCEEDED("succeeded"),
    /** 失败。 */
    FAILED("failed"),
    /** 用户/系统取消。 */
    CANCELLED("cancelled"),
    /** 结果过期。 */
    EXPIRED("expired");

    private final String wire;

    SpeechJobStatus(String wire) {
        this.wire = wire;
    }

    /** 返回持久化/接口值。 */
    public String wire() {
        return wire;
    }

    /** 是否终态。 */
    public boolean terminal() {
        return this == SUCCEEDED || this == FAILED || this == CANCELLED || this == EXPIRED;
    }

    /** 从持久化值还原。 */
    public static SpeechJobStatus fromWire(String value) {
        for (SpeechJobStatus status : values()) {
            if (status.wire.equals(value)) {
                return status;
            }
        }
        throw new IllegalArgumentException("unknown speech status: " + value);
    }
}
