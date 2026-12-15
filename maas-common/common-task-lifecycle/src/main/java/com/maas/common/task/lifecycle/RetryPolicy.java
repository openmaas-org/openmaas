package com.maas.common.task.lifecycle;

/**
 * 重试退避策略（纯函数，无状态）。
 *
 * @param maxRetries 最大重试次数（达到即耗尽）
 * @param baseMs     基础退避（毫秒）
 * @param maxMs      退避上限（毫秒）
 * @param jitter     抖动比例（0~1）
 */
public record RetryPolicy(int maxRetries, long baseMs, long maxMs, double jitter) {

    public RetryPolicy {
        if (maxRetries < 0 || baseMs <= 0 || maxMs < baseMs || jitter < 0 || jitter > 1) {
            throw new IllegalArgumentException("invalid retry policy");
        }
    }

    /** 是否重试耗尽（attempt 从 1 起）。 */
    public boolean exhausted(int attempt) {
        return attempt >= maxRetries;
    }

    /**
     * 第 attempt 次重试的延迟（毫秒）。
     *
     * @param attempt    重试序号（1 起）
     * @param randomUnit [0,1) 随机数（由调用方注入，便于测试）
     */
    public long nextDelayMs(int attempt, double randomUnit) {
        int idx = Math.max(1, attempt);
        double exp = Math.min((double) maxMs, baseMs * Math.pow(2, idx - 1));
        double factor = 1 + jitter * (2 * randomUnit - 1);
        return Math.max(0, Math.round(exp * factor));
    }
}
