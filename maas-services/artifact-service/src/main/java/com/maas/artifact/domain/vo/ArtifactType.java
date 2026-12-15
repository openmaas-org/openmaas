/*
 * AI-MaaS - AI Model as a Service Platform
 * Copyright (c) 2026 清如许 <solomonxu@163.com>
 * SPDX-License-Identifier: Apache-2.0
 */

package com.maas.artifact.domain.vo;

/**
 * 制品类型。
 *
 * <p>分层：domain。adapter/fused/quantized/merged/base_copy。</p>
 */
public enum ArtifactType {

    /** 适配器（LoRA/QLoRA 产物）。 */
    ADAPTER("adapter"),

    /** 融合模型。 */
    FUSED("fused"),

    /** 量化模型。 */
    QUANTIZED("quantized"),

    /** 合并模型。 */
    MERGED("merged"),

    /** 基座副本。 */
    BASE_COPY("base_copy"),

    /** 剪枝模型。 */
    PRUNED("pruned");

    private final String wire;

    ArtifactType(String wire) {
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
    public static ArtifactType fromWire(String value) {
        for (ArtifactType type : values()) {
            if (type.wire.equalsIgnoreCase(value)) {
                return type;
            }
        }
        throw new IllegalArgumentException("unknown ArtifactType: " + value);
    }
}
