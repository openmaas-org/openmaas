package com.maas.common.task.lifecycle;

/**
 * 任务状态契约：领域枚举实现，用于统一终态/可重试语义。
 *
 * <p>规范（见 ADR-0013）：终态集合 = {@code succeeded/cancelled/abandoned}；
 * {@code failed} 非终态（可重试，耗尽后进入 {@code abandoned}）；{@code paused} 非终态。</p>
 */
public interface TaskStatus {

    /** 数据库/WS/接口使用的 wire 值。 */
    String wire();

    /** 是否终态（不可再转换）。 */
    boolean terminal();

    /** 是否可重试（通常仅 failed）。 */
    boolean retriable();
}
