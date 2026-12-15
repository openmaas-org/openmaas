/*
 * AI-MaaS - AI Model as a Service Platform
 * Copyright (c) 2026 清如许 <solomonxu@163.com>
 * SPDX-License-Identifier: Apache-2.0
 */

package com.maas.artifact.domain.vo;

/**
 * 制品来源类型。
 *
 * <p>分层：domain。training/compression/import。</p>
 */
public enum ArtifactSourceType {

    /** 训练产出。 */
    TRAINING("training"),

    /** 压缩产出。 */
    COMPRESSION("compression"),

    /** 外部导入。 */
    IMPORT("import");

    private final String wire;

    ArtifactSourceType(String wire) {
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
    public static ArtifactSourceType fromWire(String value) {
        for (ArtifactSourceType type : values()) {
            if (type.wire.equalsIgnoreCase(value)) {
                return type;
            }
        }
        throw new IllegalArgumentException("unknown ArtifactSourceType: " + value);
    }
}
