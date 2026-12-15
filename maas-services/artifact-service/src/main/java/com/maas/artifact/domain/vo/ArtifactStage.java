/*
 * AI-MaaS - AI Model as a Service Platform
 * Copyright (c) 2026 清如许 <solomonxu@163.com>
 * SPDX-License-Identifier: Apache-2.0
 */

package com.maas.artifact.domain.vo;

/**
 * 制品晋级阶段。
 *
 * <p>分层：domain。DEV → STAGING → PROD，只前进不后退。</p>
 */
public enum ArtifactStage {

    /** 开发阶段。 */
    DEV("DEV"),

    /** 预发阶段。 */
    STAGING("STAGING"),

    /** 生产阶段。 */
    PROD("PROD");

    private final String wire;

    ArtifactStage(String wire) {
        this.wire = wire;
    }

    /** wire 值（大写）。 */
    public String wire() {
        return wire;
    }

    /** 阶段序号，用于比较前进/后退。 */
    public int order() {
        return ordinal();
    }

    /**
     * 由 wire 值解析（大小写不敏感）。
     *
     * @param value wire 值
     * @return 对应枚举
     * @throws IllegalArgumentException 未知取值
     */
    public static ArtifactStage fromWire(String value) {
        for (ArtifactStage stage : values()) {
            if (stage.wire.equalsIgnoreCase(value)) {
                return stage;
            }
        }
        throw new IllegalArgumentException("unknown ArtifactStage: " + value);
    }
}
