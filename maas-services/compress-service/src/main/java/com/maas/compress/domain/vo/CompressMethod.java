/*
 * AI-MaaS - AI Model as a Service Platform
 * Copyright (c) 2026 清如许 <solomonxu@163.com>
 * SPDX-License-Identifier: Apache-2.0
 */

package com.maas.compress.domain.vo;

/**
 * 压缩方法（wire 值对应 WS 协议 compressSpec.method）。
 *
 * <p>分层：domain。awq/gptq/prune/distill。</p>
 */
public enum CompressMethod {
    AWQ("awq"), GPTQ("gptq"), PRUNE("prune"), DISTILL("distill"), GGUF("gguf");

    private final String wire;

    CompressMethod(String wire) {
        this.wire = wire;
    }

    public String wire() {
        return wire;
    }

    public static CompressMethod fromWire(String value) {
        for (CompressMethod m : values()) {
            if (m.wire.equalsIgnoreCase(value)) {
                return m;
            }
        }
        throw new IllegalArgumentException("unknown CompressMethod: " + value);
    }
}
