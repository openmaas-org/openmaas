package com.maas.common.task.lifecycle;

import java.time.Duration;
import java.time.Instant;

/**
 * 终态任务保留策略（纯函数）：按天数或条数判定可清理。
 *
 * @param days  保留天数（&lt;=0 关闭按天判定）
 * @param count 每主体保留最近条数（&lt;=0 关闭按条数判定）
 */
public record RetentionPolicy(int days, int count) {

    /** 是否已超保留天数（终态任务）。 */
    public boolean expired(Instant createdAt, Instant now) {
        return days > 0 && createdAt != null && now != null
                && createdAt.isBefore(now.minus(Duration.ofDays(days)));
    }

    /** 保留条数（&lt;=0 表示不限制）。 */
    public int keepCount() {
        return count;
    }
}
