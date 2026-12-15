package com.maas.basemodel.domain.vo;

import com.maas.common.task.lifecycle.TaskStatus;

/** 基模收尾扫描任务状态（对齐 ADR-0013）。 */
public enum AssetScanStatus implements TaskStatus {

    PENDING("pending", false, false),
    RUNNING("running", false, false),
    SUCCEEDED("succeeded", true, false),
    FAILED("failed", false, true),
    CANCELLED("cancelled", true, false),
    ABANDONED("abandoned", true, false);

    private final String wire;
    private final boolean terminal;
    private final boolean retriable;

    AssetScanStatus(String wire, boolean terminal, boolean retriable) {
        this.wire = wire;
        this.terminal = terminal;
        this.retriable = retriable;
    }

    @Override public String wire() { return wire; }
    @Override public boolean terminal() { return terminal; }
    @Override public boolean retriable() { return retriable; }

    public boolean isTerminal() { return terminal; }

    /** 由 wire 解析。 */
    public static AssetScanStatus fromWire(String value) {
        for (AssetScanStatus s : values()) {
            if (s.wire.equals(value)) {
                return s;
            }
        }
        throw new IllegalArgumentException("unknown AssetScanStatus: " + value);
    }
}
