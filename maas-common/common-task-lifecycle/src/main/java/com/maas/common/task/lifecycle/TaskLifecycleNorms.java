package com.maas.common.task.lifecycle;

import java.util.Collection;
import java.util.Set;

/**
 * 生命周期规范常量与校验（ADR-0013）。
 *
 * <p>统一 wire 与语义：终态 = {@code succeeded/cancelled/abandoned}；
 * {@code failed} 非终态且可重试；{@code paused} 非终态。</p>
 */
public final class TaskLifecycleNorms {

    public static final String PENDING = "pending";
    public static final String RUNNING = "running";
    public static final String PAUSED = "paused";
    public static final String SUCCEEDED = "succeeded";
    public static final String FAILED = "failed";
    public static final String CANCELLED = "cancelled";
    public static final String ABANDONED = "abandoned";

    /** 规范非终态且不可重试集合（用于线束语义一致性校验）。 */
    public static final Set<String> ACTIVE = Set.of(PENDING, RUNNING, PAUSED);

    /** 规范终态集合。 */
    public static final Set<String> TERMINAL = Set.of(SUCCEEDED, CANCELLED, ABANDONED);

    /** 规范可重试集合。 */
    public static final Set<String> RETRIABLE = Set.of(FAILED);

    private TaskLifecycleNorms() {
    }

    public static boolean isTerminalWire(String wire) {
        return wire != null && TERMINAL.contains(wire);
    }

    public static boolean isRetriableWire(String wire) {
        return wire != null && RETRIABLE.contains(wire);
    }

    /**
     * 校验状态集合符合规范。
     *
     * @param statuses 领域状态集合
     * @throws IllegalStateException 违反规范
     */
    public static void assertConforms(Collection<? extends TaskStatus> statuses) {
        if (statuses == null || statuses.isEmpty()) {
            throw new IllegalStateException("statuses is empty");
        }
        for (TaskStatus s : statuses) {
            String w = s.wire();
            if (w == null || w.isBlank()) {
                throw new IllegalStateException("status wire is blank");
            }
            boolean expectTerminal = TERMINAL.contains(w);
            boolean canonical = expectTerminal || RETRIABLE.contains(w) || ACTIVE.contains(w);
            if (!canonical) {
                // 领域扩展状态（如 ready/warn/blocked/quarantined）：允许自定义终态/可重试语义
                continue;
            }
            if (s.terminal() != expectTerminal) {
                throw new IllegalStateException("status " + w + " terminal=" + s.terminal()
                        + " 与规范终态集合不一致（期望 terminal=" + expectTerminal + "）");
            }
            boolean expectRetriable = RETRIABLE.contains(w);
            if (expectRetriable && !s.retriable()) {
                throw new IllegalStateException("status " + w + " 应可重试（retriable=true）");
            }
            if (!expectRetriable && s.retriable()) {
                throw new IllegalStateException("status " + w + " 不应可重试（retriable=false）");
            }
        }
    }
}
