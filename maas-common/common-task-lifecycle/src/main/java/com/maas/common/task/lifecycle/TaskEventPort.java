package com.maas.common.task.lifecycle;

/**
 * 任务事件追加端口：幂等（eventId）+ 单调序由实现保证。
 */
public interface TaskEventPort {

    /**
     * 追加一条事件。
     *
     * @param taskId   任务 ID
     * @param event    事件名（规范见 ADR-0013）
     * @param fromWire 原状态 wire（可空）
     * @param toWire   目标状态 wire（可空）
     * @param operator 操作人（system/user）
     * @param detail   明细 JSON（可空）
     * @param eventId  幂等键（可空）
     */
    void append(long taskId, String event, String fromWire, String toWire,
                String operator, String detail, String eventId);
}
