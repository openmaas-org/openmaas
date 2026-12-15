/*
 * AI-MaaS - AI Model as a Service Platform
 * Copyright (c) 2026 清如许 <solomonxu@163.com>
 * SPDX-License-Identifier: Apache-2.0
 */

package com.maas.artifact.domain.vo;

/**
 * 制品状态。
 *
 * <p>分层：domain。registered/available/deprecated/deleted。</p>
 */
public enum ArtifactStatus {

    /** 已注册。 */
    REGISTERED("registered"),

    /** 可用。 */
    AVAILABLE("available"),

    /** 已弃用。 */
    DEPRECATED("deprecated"),

    /** 已删除。 */
    DELETED("deleted");

    private final String wire;

    ArtifactStatus(String wire) {
        this.wire = wire;
    }

    /** wire 值。 */
    public String wire() {
        return wire;
    }

    /**
     * 由 wire 值解析（大小写不敏感）。
     *
     * @param value wire 值
     * @return 对应枚举
     * @throws IllegalArgumentException 未知取值
     */
    public static ArtifactStatus fromWire(String value) {
        for (ArtifactStatus status : values()) {
            if (status.wire.equalsIgnoreCase(value)) {
                return status;
            }
        }
        throw new IllegalArgumentException("unknown ArtifactStatus: " + value);
    }
}
