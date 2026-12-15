package com.maas.dataset.domain.vo;

import com.maas.common.task.lifecycle.TaskStatus;

/**
 * 数据集导入任务状态（对齐 ADR-0013 规范）。
 *
 * <p>终态 = SUCCEEDED/CANCELLED/ABANDONED；FAILED 非终态（可重试，耗尽→ABANDONED）。</p>
 */
public enum ImportStatus implements TaskStatus {

    /** 已创建，等待导入节点。 */
    PENDING("pending", false, false),

    /** 导入中。 */
    RUNNING("running", false, false),

    /** 已暂停（非终态，可恢复续传）。 */
    PAUSED("paused", false, false),

    /** 成功。 */
    SUCCEEDED("succeeded", true, false),

    /** 失败（可重试）。 */
    FAILED("failed", false, true),

    /** 已取消。 */
    CANCELLED("cancelled", true, false),

    /** 重试耗尽后放弃（终态）。 */
    ABANDONED("abandoned", true, false);

    private final String wire;
    private final boolean terminal;
    private final boolean retriable;

    ImportStatus(String wire, boolean terminal, boolean retriable) {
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

    /**
     * 由 wire 值解析（兼容历史：未知视为 FAILED 以免阻塞）。
     *
     * @param value wire 值
     * @return 状态
     */
    public static ImportStatus fromWire(String value) {
        for (ImportStatus s : values()) {
            if (s.wire.equals(value)) {
                return s;
            }
        }
        throw new IllegalArgumentException("unknown ImportStatus: " + value);
    }
}
