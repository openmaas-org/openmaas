/*
 * AI-MaaS - AI Model as a Service Platform
 * Copyright (c) 2026 清如许 <solomonxu@163.com>
 * SPDX-License-Identifier: Apache-2.0
 */

package com.maas.training.domain.vo;

/**
 * 训练任务状态。
 *
 * <p>分层：domain。合法流转：pending→queued→running→succeeded/failed；running→paused→cancelled；任意非终态→cancelled。</p>
 */
public enum JobStatus {

    /** 已提交，等待调度。 */
    PENDING("pending"),

    /** 已入队，等待资源。 */
    QUEUED("queued"),

    /** 执行中。 */
    RUNNING("running"),

    /** 成功。 */
    SUCCEEDED("succeeded"),

    /** 已暂停（运行时优雅停止，可从检查点续跑）。 */
    PAUSED("paused"),

    /** 失败（可重试）。 */
    FAILED("failed"),

    /** 已取消。 */
    CANCELLED("cancelled"),

    /** 已放弃（重试耗尽或人工放弃，终态）。 */
    ABANDONED("abandoned");

    private final String wire;

    JobStatus(String wire) {
        this.wire = wire;
    }

    /** wire 值。 */
    public String wire() {
        return wire;
    }

    /** 是否终态（FAILED 可由上层决定是否重入队；ABANDONED 为终态）。 */
    public boolean isTerminal() {
        return this == SUCCEEDED || this == CANCELLED || this == ABANDONED;
    }

    /**
     * 由 wire 值解析。
     *
     * @param value wire 值
     * @return 对应枚举
     * @throws IllegalArgumentException 未知取值
     */
    public static JobStatus fromWire(String value) {
        for (JobStatus status : values()) {
            if (status.wire.equals(value)) {
                return status;
            }
        }
        throw new IllegalArgumentException("unknown JobStatus: " + value);
    }
}
