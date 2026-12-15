/*
 * AI-MaaS - AI Model as a Service Platform
 * Copyright (c) 2026 清如许 <solomonxu@163.com>
 * SPDX-License-Identifier: Apache-2.0
 */

package com.maas.basemodel.domain.vo;

/**
 * 基模状态。
 *
 * <p>分层：domain。语义：模型是否可用于后续训练/推理；拉取进度不在此体现，见 {@link PullStatus}。</p>
 */
public enum ModelStatus {

    /** 已注册，尚未拉取或拉取未完成。 */
    REGISTERED("registered"),

    /** 权重已落 MinIO，可用。 */
    AVAILABLE("available"),

    /** 标记下线，不可用。 */
    OFFLINE("offline"),

    /** 已废弃，不可再拉取。 */
    DEPRECATED("deprecated");

    private final String wire;

    ModelStatus(String wire) {
        this.wire = wire;
    }

    /** wire 值（数据库/接口使用）。 */
    public String wire() {
        return wire;
    }

    /**
     * 由 wire 值解析。
     *
     * @param value wire 值
     * @return 对应枚举
     * @throws IllegalArgumentException 未知取值
     */
    public static ModelStatus fromWire(String value) {
        for (ModelStatus status : values()) {
            if (status.wire.equals(value)) {
                return status;
            }
        }
        throw new IllegalArgumentException("unknown ModelStatus: " + value);
    }
}
