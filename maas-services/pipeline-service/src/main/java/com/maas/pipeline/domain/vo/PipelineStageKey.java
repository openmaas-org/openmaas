/*
 * AI-MaaS - AI Model as a Service Platform
 * Copyright (c) 2026 清如许 <solomonxu@163.com>
 * SPDX-License-Identifier: Apache-2.0
 */

package com.maas.pipeline.domain.vo;

/**
 * 流水线阶段键。
 *
 * <p>分层：domain。</p>
 */
public enum PipelineStageKey {

    /** 基座模型准备。 */
    BASE_MODEL("BASE_MODEL", "基座模型"),

    /** 数据集准备。 */
    DATASET("DATASET", "数据集"),

    /** 训练。 */
    TRAINING("TRAINING", "训练"),

    /** 制品注册/确认。 */
    ARTIFACT("ARTIFACT", "模型制品"),

    /** 推理部署。 */
    INFERENCE("INFERENCE", "推理服务"),

    /** 模型评测。 */
    EVALUATION("EVALUATION", "模型评测");

    private final String wire;
    private final String label;

    PipelineStageKey(String wire, String label) {
        this.wire = wire;
        this.label = label;
    }

    /** wire 值。 */
    public String wire() {
        return wire;
    }

    /** 中文标签。 */
    public String label() {
        return label;
    }

    /** 由 wire 值解析。 */
    public static PipelineStageKey fromWire(String value) {
        for (PipelineStageKey key : values()) {
            if (key.wire.equalsIgnoreCase(value)) {
                return key;
            }
        }
        throw new IllegalArgumentException("unknown PipelineStageKey: " + value);
    }
}
