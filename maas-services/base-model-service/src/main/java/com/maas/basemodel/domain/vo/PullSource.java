/*
 * AI-MaaS - AI Model as a Service Platform
 * Copyright (c) 2026 清如许 <solomonxu@163.com>
 * SPDX-License-Identifier: Apache-2.0
 */

package com.maas.basemodel.domain.vo;

/**
 * 拉取来源。
 *
 * <p>分层：domain。M0 仅支持 HuggingFace，ModelScope 预留。</p>
 */
public enum PullSource {

    /** HuggingFace（含 hf-mirror 镜像）。 */
    HF("hf"),

    /** ModelScope，M0 不实现。 */
    MODELSCOPE("modelscope");

    private final String wire;

    PullSource(String wire) {
        this.wire = wire;
    }

    /** wire 值（数据库/接口使用）。 */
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
    public static PullSource fromWire(String value) {
        for (PullSource source : values()) {
            if (source.wire.equalsIgnoreCase(value)) {
                return source;
            }
        }
        throw new IllegalArgumentException("unknown PullSource: " + value);
    }
}
