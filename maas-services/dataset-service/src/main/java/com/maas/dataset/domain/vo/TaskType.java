/*
 * AI-MaaS - AI Model as a Service Platform
 * Copyright (c) 2026 清如许 <solomonxu@163.com>
 * SPDX-License-Identifier: Apache-2.0
 */

package com.maas.dataset.domain.vo;

/**
 * 数据集任务类型。
 *
 * <p>分层：domain。sft/dpo/pretrain/rm。</p>
 */
public enum TaskType {

    /** 监督微调。 */
    SFT("sft"),

    /** 偏好对齐。 */
    DPO("dpo"),

    /** 预训练。 */
    PRETRAIN("pretrain"),

    /** 奖励模型。 */
    RM("rm");

    private final String wire;

    TaskType(String wire) {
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
    public static TaskType fromWire(String value) {
        for (TaskType type : values()) {
            if (type.wire.equalsIgnoreCase(value)) {
                return type;
            }
        }
        throw new IllegalArgumentException("unknown TaskType: " + value);
    }
}
