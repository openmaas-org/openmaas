/*
 * AI-MaaS - AI Model as a Service Platform
 * Copyright (c) 2026 清如许 <solomonxu@163.com>
 * SPDX-License-Identifier: Apache-2.0
 */

package com.maas.dataset.domain.vo;

import com.maas.common.task.lifecycle.TaskStatus;

/**
 * 数据集收尾扫描任务状态（对齐 ADR-0013）。
 *
 * <p>终态：succeeded/cancelled/abandoned；failed 非终态（可重试）。</p>
 */
public enum DatasetScanStatus implements TaskStatus {

    PENDING("pending", false, false),
    RUNNING("running", false, false),
    SUCCEEDED("succeeded", true, false),
    FAILED("failed", false, true),
    CANCELLED("cancelled", true, false),
    ABANDONED("abandoned", true, false);

    private final String wire;
    private final boolean terminal;
    private final boolean retriable;

    DatasetScanStatus(String wire, boolean terminal, boolean retriable) {
        this.wire = wire;
        this.terminal = terminal;
        this.retriable = retriable;
    }

    @Override
    public String wire() {
        return wire;
    }

    @Override
    public boolean terminal() {
        return terminal;
    }

    @Override
    public boolean retriable() {
        return retriable;
    }

    /** 是否终态。 */
    public boolean isTerminal() {
        return terminal;
    }

    /** 由 wire 解析。 */
    public static DatasetScanStatus fromWire(String value) {
        for (DatasetScanStatus s : values()) {
            if (s.wire.equals(value)) {
                return s;
            }
        }
        throw new IllegalArgumentException("unknown DatasetScanStatus: " + value);
    }
}
