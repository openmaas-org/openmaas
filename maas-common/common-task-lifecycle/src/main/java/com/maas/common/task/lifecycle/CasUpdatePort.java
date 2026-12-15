package com.maas.common.task.lifecycle;

import java.util.Map;

/**
 * 乐观锁 CAS 更新端口：领域/基础设施提供实现（如 MyBatis）。
 *
 * <p>共享“机制”而非“数据”：内核只定义端口，具体表与事务由各服务实现。</p>
 */
public interface CasUpdatePort {

    /**
     * 以期望状态与版本做条件更新。
     *
     * @param taskId          任务 ID
     * @param expectedWire    期望当前状态 wire
     * @param expectedVersion 期望版本（乐观锁）
     * @param sets            需更新的列
     * @return 影响行数（1 成功、0 冲突）
     */
    int casUpdate(long taskId, String expectedWire, int expectedVersion, Map<String, Object> sets);
}
