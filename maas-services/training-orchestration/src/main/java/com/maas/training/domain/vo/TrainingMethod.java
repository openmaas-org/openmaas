/*
 * AI-MaaS - AI Model as a Service Platform
 * Copyright (c) 2026 清如许 <solomonxu@163.com>
 * SPDX-License-Identifier: Apache-2.0
 */

package com.maas.training.domain.vo;

/**
 * 训练方法。
 *
 * <p>分层：domain。lora/qlora/full/dpo/pretrain/eval。</p>
 */
public enum TrainingMethod {

    /** LoRA 低秩微调。 */
    LORA("lora"),

    /** QLoRA 量化低秩微调。 */
    QLORA("qlora"),

    /** 全参微调。 */
    FULL("full"),

    /** DPO 偏好对齐。 */
    DPO("dpo"),

    /** 预训练。 */
    PRETRAIN("pretrain"),

    /** SFT 指令微调。 */
    SFT("sft"),

    /** ORPO 偏好对齐。 */
    ORPO("orpo"),

    /** 蒸馏。 */
    DISTILLATION("distillation"),

    /** GRPO 组相对策略优化（RL）。 */
    GRPO("grpo"),

    /** PPO 近端策略优化（RL）。 */
    PPO("ppo"),

    /** 评测（不训练，产出任务指标）。 */
    EVAL("eval");

    private final String wire;

    TrainingMethod(String wire) {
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
    public static TrainingMethod fromWire(String value) {
        for (TrainingMethod method : values()) {
            if (method.wire.equalsIgnoreCase(value)) {
                return method;
            }
        }
        throw new IllegalArgumentException("unknown TrainingMethod: " + value);
    }
}
