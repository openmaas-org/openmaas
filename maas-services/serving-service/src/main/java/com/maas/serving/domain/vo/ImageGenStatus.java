/*
 * AI-MaaS - AI Model as a Service Platform
 * Copyright (c) 2026 清如许 <solomonxu@163.com>
 * SPDX-License-Identifier: Apache-2.0
 */

package com.maas.serving.domain.vo;

/**
 * 图像生成任务状态（ADR-0018）。
 *
 * <p>分层：domain。终态无出边；租约超时仅允许回到 queued。</p>
 */
public enum ImageGenStatus {
    QUEUED("queued"),
    LEASED("leased"),
    LOADING("loading"),
    RUNNING("running"),
    POSTPROCESSING("postprocessing"),
    SUCCEEDED("succeeded"),
    FAILED("failed"),
    CANCELLED("cancelled");

    private final String wire;

    ImageGenStatus(String wire) {
        this.wire = wire;
    }

    /** wire 值（数据库/API）。 */
    public String wire() {
        return wire;
    }

    /** 是否终态。 */
    public boolean terminal() {
        return this == SUCCEEDED || this == FAILED || this == CANCELLED;
    }

    /** 是否已占用 worker 租约。 */
    public boolean leased() {
        return this == LEASED || this == LOADING || this == RUNNING || this == POSTPROCESSING;
    }

    /** 从 wire 值解析。 */
    public static ImageGenStatus fromWire(String value) {
        for (ImageGenStatus status : values()) {
            if (status.wire.equalsIgnoreCase(value)) {
                return status;
            }
        }
        throw new IllegalArgumentException("非法图像生成任务状态: " + value);
    }
}
