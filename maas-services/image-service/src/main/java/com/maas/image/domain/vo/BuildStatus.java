/*
 * AI-MaaS - AI Model as a Service Platform
 * Copyright (c) 2026 清如许 <solomonxu@163.com>
 * SPDX-License-Identifier: Apache-2.0
 */

package com.maas.image.domain.vo;

/**
 * 镜像构建任务状态（ADR-0010，语义对齐训练任务）。
 *
 * <p>分层：domain。合法流转：pending→running→succeeded/failed/cancelled；failed→running（重试）。</p>
 */
public enum BuildStatus {

    /** 已提交待构建。 */
    PENDING("pending"),
    /** 已准入入队（待资源/依赖）。 */
    QUEUED("queued"),
    /** 构建中。 */
    RUNNING("running"),
    /** 已暂停（保留资源语义；见 ADR-0012 §6）。 */
    PAUSED("paused"),
    /** 取消清理中（过渡态）。 */
    CANCELLING("cancelling"),
    /** 成功。 */
    SUCCEEDED("succeeded"),
    /** 失败（可重试）。 */
    FAILED("failed"),
    /** 已取消。 */
    CANCELLED("cancelled"),
    /** 已放弃（重试耗尽/不可重试/人工放弃）。 */
    ABANDONED("abandoned");

    private final String wire;

    BuildStatus(String wire) {
        this.wire = wire;
    }

    /** wire 值。 */
    public String wire() {
        return wire;
    }

    /** 是否终态。 */
    public boolean isTerminal() {
        return this == SUCCEEDED || this == CANCELLED || this == ABANDONED;
    }

    /**
     * 由 wire 解析。
     *
     * @param value wire
     * @return 枚举
     */
    public static BuildStatus fromWire(String value) {
        for (BuildStatus s : values()) {
            if (s.wire.equals(value)) {
                return s;
            }
        }
        throw new IllegalArgumentException("unknown BuildStatus: " + value);
    }
}
