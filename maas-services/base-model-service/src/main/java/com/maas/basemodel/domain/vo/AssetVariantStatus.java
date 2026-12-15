package com.maas.basemodel.domain.vo;

import com.maas.common.task.lifecycle.TaskStatus;

/**
 * 基模变体资产状态（见 docs/plan/base-model/base-model-post-pull-plan.md §1.1）。
 *
 * <p>终态：ready/abandoned；域外终态（可逆）：blocked/quarantined；failed 非终态可重试。</p>
 */
public enum AssetVariantStatus implements TaskStatus {

    PULLED("pulled", false, false),
    VERIFYING("verifying", false, false),
    SCANNING("scanning", false, false),
    METADATA_EXTRACTING("metadata_extracting", false, false),
    COMPLIANCE_CHECKING("compliance_checking", false, false),
    FAILED("failed", false, true),
    READY("ready", true, false),
    WARN("warn", true, false),
    BLOCKED("blocked", false, false),
    QUARANTINED("quarantined", false, false),
    ABANDONED("abandoned", true, false);

    private final String wire;
    private final boolean terminal;
    private final boolean retriable;

    AssetVariantStatus(String wire, boolean terminal, boolean retriable) {
        this.wire = wire;
        this.terminal = terminal;
        this.retriable = retriable;
    }

    @Override public String wire() { return wire; }
    @Override public boolean terminal() { return terminal; }
    @Override public boolean retriable() { return retriable; }

    public boolean isTerminal() { return terminal; }

    /** 可调度：ready 或 warn（warn 需策略/人工确认后由上层放行）。 */
    public boolean schedulable() { return this == READY || this == WARN; }

    /** 由 wire 解析。 */
    public static AssetVariantStatus fromWire(String value) {
        for (AssetVariantStatus s : values()) {
            if (s.wire.equals(value)) {
                return s;
            }
        }
        throw new IllegalArgumentException("unknown AssetVariantStatus: " + value);
    }
}
