/*
 * AI-MaaS - AI Model as a Service Platform
 * Copyright (c) 2026 清如许 <solomonxu@163.com>
 * SPDX-License-Identifier: Apache-2.0
 */

package com.maas.dataset.domain.vo;

/**
 * 数据集状态。
 *
 * <p>分层：domain。合法流转：created→uploading→validating→available/invalid；available→archived。</p>
 */
public enum DatasetStatus {

    /** 已注册，尚未上传文件。 */
    CREATED("created"),

    /** 文件上传中。 */
    UPLOADING("uploading"),

    /** 已上传，校验中。 */
    VALIDATING("validating"),

    /** 校验通过，可用。 */
    AVAILABLE("available"),

    /** 校验失败。 */
    INVALID("invalid"),

    /** 已归档。 */
    ARCHIVED("archived");

    private final String wire;

    DatasetStatus(String wire) {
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
    public static DatasetStatus fromWire(String value) {
        for (DatasetStatus status : values()) {
            if (status.wire.equals(value)) {
                return status;
            }
        }
        throw new IllegalArgumentException("unknown DatasetStatus: " + value);
    }
}
