/*
 * AI-MaaS - AI Model as a Service Platform
 * Copyright (c) 2026 清如许 <solomonxu@163.com>
 * SPDX-License-Identifier: Apache-2.0
 */

package com.maas.dataset.domain.vo;

/**
 * 数据集用途。
 *
 * <p>分层：domain。与训练任务类型（{@link TaskType}）正交，用于区分数据资产职责。</p>
 */
public enum DatasetPurpose {

    /** 源数据/原始语料。 */
    SOURCE("source"),

    /** 训练数据。 */
    TRAINING("training"),

    /** 压缩校准数据。 */
    CALIBRATION("calibration"),

    /** 发布门禁金标数据。 */
    GOLDEN("golden"),

    /** 保真/通用能力评测数据。 */
    FIDELITY("fidelity"),

    /** 知识库/检索语料。 */
    KNOWLEDGE("knowledge"),

    /** 业务回归数据。 */
    REGRESSION("regression"),

    /** 安全与边界数据。 */
    SAFETY("safety"),

    /** 测试夹具，不进入正式资产。 */
    TEST_FIXTURE("test-fixture");

    private final String wire;

    DatasetPurpose(String wire) {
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
    public static DatasetPurpose fromWire(String value) {
        for (DatasetPurpose purpose : values()) {
            if (purpose.wire.equalsIgnoreCase(value)) {
                return purpose;
            }
        }
        throw new IllegalArgumentException("unknown DatasetPurpose: " + value);
    }
}
