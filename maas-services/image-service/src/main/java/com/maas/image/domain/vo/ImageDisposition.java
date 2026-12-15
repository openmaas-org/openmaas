/*
 * AI-MaaS - AI Model as a Service Platform
 * Copyright (c) 2026 清如许 <solomonxu@163.com>
 * SPDX-License-Identifier: Apache-2.0
 */

package com.maas.image.domain.vo;

/**
 * 镜像处置策略（M2-a）：按漏洞严重度/许可证计算，用于构建后强制治理。
 *
 * <p>wire 值小写；strictest 取更严格者（ALLOW &lt; WARN &lt; BLOCK &lt; QUARANTINE）。</p>
 */
public enum ImageDisposition {
    ALLOW("allow", 0),
    WARN("warn", 1),
    BLOCK("block", 2),
    QUARANTINE("quarantine", 3);

    private final String wire;
    private final int rank;

    ImageDisposition(String wire, int rank) {
        this.wire = wire;
        this.rank = rank;
    }

    /** 对外 wire 值。 */
    public String wire() {
        return wire;
    }

    /** 严格度（越大越严格）。 */
    public int rank() {
        return rank;
    }

    /** 取更严格者。 */
    public static ImageDisposition strictest(ImageDisposition a, ImageDisposition b) {
        if (a == null) {
            return b;
        }
        if (b == null) {
            return a;
        }
        return a.rank >= b.rank ? a : b;
    }

    /** 解析 wire 值（未知/null → ALLOW）。 */
    public static ImageDisposition from(String value) {
        if (value == null) {
            return ALLOW;
        }
        for (ImageDisposition d : values()) {
            if (d.wire.equalsIgnoreCase(value.trim())) {
                return d;
            }
        }
        return ALLOW;
    }

    /** 是否阻断使用/晋级（block/quarantine）。 */
    public boolean blocking() {
        return this == BLOCK || this == QUARANTINE;
    }
}
