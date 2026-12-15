package com.maas.common.task.lifecycle;

import java.time.Instant;

/**
 * 心跳/阶段超时看门狗策略（纯函数）。
 *
 * @param ttlMs 心跳/阶段 TTL（毫秒；&lt;=0 表示关闭）
 */
public record WatchdogPolicy(long ttlMs) {

    /** 由当前时间计算截止时间；关闭时返回 null。 */
    public Instant deadline(Instant now) {
        return ttlMs <= 0 || now == null ? null : now.plusMillis(ttlMs);
    }

    /** 是否超时。 */
    public boolean timedOut(Instant deadline, Instant now) {
        return deadline != null && now != null && now.isAfter(deadline);
    }
}
