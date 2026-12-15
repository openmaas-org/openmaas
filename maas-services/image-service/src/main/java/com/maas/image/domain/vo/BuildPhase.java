/*
 * AI-MaaS - AI Model as a Service Platform
 * Copyright (c) 2026 清如许 <solomonxu@163.com>
 * SPDX-License-Identifier: Apache-2.0
 */

package com.maas.image.domain.vo;

import java.util.Locale;

/** 构建内部阶段（ADR-0012）：RUNNING 内部进度，用于步骤条展示，非对外状态。 */
public enum BuildPhase {

    /** 校验/规划前检查。 */
    VALIDATING("validating"),
    /** 解析依赖与构建计划。 */
    PLANNING("planning"),
    /** 实际构建（拉 base/装包/注入/构建）。 */
    BUILDING("building"),
    /** 推送镜像。 */
    PUSHING("pushing");

    private final String wire;

    BuildPhase(String wire) {
        this.wire = wire;
    }

    /** wire 值。 */
    public String wire() {
        return wire;
    }

    /**
     * 归一化上游 phase：命中返回标准 wire，未知/空归入 BUILDING。
     *
     * @param value 原始 phase
     * @return 标准 wire（非空）
     */
    public static String normalize(String value) {
        if (value == null || value.isBlank()) {
            return BUILDING.wire;
        }
        String v = value.trim().toLowerCase(Locale.ROOT);
        for (BuildPhase p : values()) {
            if (p.wire.equals(v)) {
                return p.wire;
            }
        }
        return BUILDING.wire;
    }

    /** 是否合法 phase。 */
    public static boolean isKnown(String value) {
        if (value == null) {
            return false;
        }
        String v = value.trim().toLowerCase(Locale.ROOT);
        for (BuildPhase p : values()) {
            if (p.wire.equals(v)) {
                return true;
            }
        }
        return false;
    }
}
