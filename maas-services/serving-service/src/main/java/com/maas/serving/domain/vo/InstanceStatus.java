/*
 * AI-MaaS - AI Model as a Service Platform
 * Copyright (c) 2026 清如许 <solomonxu@163.com>
 * SPDX-License-Identifier: Apache-2.0
 */

package com.maas.serving.domain.vo;

/**
 * 推理实例状态。
 *
 * <p>分层：domain。简化 M0：creating→deploying→running；stop→stopped；异常→failed。</p>
 */
public enum InstanceStatus {

    /** 创建中。 */
    CREATING("creating"),

    /** 部署中。 */
    DEPLOYING("deploying"),

    /** 运行中。 */
    RUNNING("running"),

    /** 停止中（已请求运行时停止，等待确认）。 */
    STOPPING("stopping"),

    /** 升级中。 */
    UPGRADING("upgrading"),

    /** 降级。 */
    DEGRADED("degraded"),

    /** 失败。 */
    FAILED("failed"),

    /** 已停止。 */
    STOPPED("stopped");

    private final String wire;

    InstanceStatus(String wire) {
        this.wire = wire;
    }

    public String wire() {
        return wire;
    }

    /** 是否可删除（终态）。 */
    public boolean isDeletable() {
        return this == STOPPED || this == FAILED;
    }

    /**
     * 由 wire 值解析。
     *
     * @param value wire 值
     * @return 枚举
     */
    public static InstanceStatus fromWire(String value) {
        for (InstanceStatus status : values()) {
            if (status.wire.equalsIgnoreCase(value)) {
                return status;
            }
        }
        throw new IllegalArgumentException("unknown InstanceStatus: " + value);
    }
}
