/*
 * AI-MaaS - AI Model as a Service Platform
 * Copyright (c) 2026 清如许 <solomonxu@163.com>
 * SPDX-License-Identifier: Apache-2.0
 */

package com.maas.basemodel.domain.vo;

import com.maas.common.task.lifecycle.TaskStatus;

/**
 * 拉取任务状态（对齐 ADR-0013 规范）。
 *
 * <p>终态 = SUCCEEDED/CANCELLED/ABANDONED；FAILED 非终态（可重试，耗尽→ABANDONED）；
 * PAUSED 非终态（保留断点可恢复）。</p>
 */
public enum PullStatus implements TaskStatus {

    /** 已创建，等待下发或等待 puller 上线。 */
    PENDING("pending", false, false),

    /** puller 已受理，下载/上传中。 */
    RUNNING("running", false, false),

    /** 已暂停（非终态，可恢复续传）。 */
    PAUSED("paused", false, false),

    /** 全部文件落 MinIO 且清单已写。 */
    SUCCEEDED("succeeded", true, false),

    /** 失败（非终态，可重试）。 */
    FAILED("failed", false, true),

    /** 已取消。 */
    CANCELLED("cancelled", true, false),

    /** 重试耗尽后放弃（终态）。 */
    ABANDONED("abandoned", true, false);

    private final String wire;
    private final boolean terminal;
    private final boolean retriable;

    PullStatus(String wire, boolean terminal, boolean retriable) {
        this.wire = wire;
        this.terminal = terminal;
        this.retriable = retriable;
    }

    @Override
    public String wire() {
        return wire;
    }

    @Override
    public boolean terminal() {
        return terminal;
    }

    @Override
    public boolean retriable() {
        return retriable;
    }

    /** 是否为终态。 */
    public boolean isTerminal() {
        return terminal;
    }

    /**
     * 由 wire 值解析。
     *
     * @param value wire 值
     * @return 对应枚举
     * @throws IllegalArgumentException 未知取值
     */
    public static PullStatus fromWire(String value) {
        for (PullStatus status : values()) {
            if (status.wire.equals(value)) {
                return status;
            }
        }
        throw new IllegalArgumentException("unknown PullStatus: " + value);
    }
}
