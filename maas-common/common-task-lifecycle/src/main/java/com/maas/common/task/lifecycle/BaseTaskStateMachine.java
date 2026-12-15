package com.maas.common.task.lifecycle;

import java.util.Collection;
import java.util.List;

/**
 * 薄任务状态机：领域声明状态集与转换表，本类提供校验与查询（无副作用）。
 *
 * <p>领域差异（phase、依赖门控、暂停物理语义、完成副作用）保留在领域层。</p>
 *
 * @param <S> 状态枚举（实现 {@link TaskStatus}）
 * @param <E> 事件枚举
 */
public abstract class BaseTaskStateMachine<S extends Enum<S> & TaskStatus, E extends Enum<E>> {

    /** 全部状态（含无入/出边的状态）。 */
    protected abstract Collection<S> states();

    /** 转换表（from + event → to）。 */
    protected abstract List<Transition<S, E>> transitions();

    /**
     * 计算目标状态。
     *
     * @param from  当前状态
     * @param event 事件
     * @return 目标状态
     * @throws IllegalTransitionException 非法转换
     */
    public S transition(S from, E event) {
        for (Transition<S, E> t : transitions()) {
            if (t.from() == from && t.event() == event) {
                return t.to();
            }
        }
        throw new IllegalTransitionException("illegal transition: " + wire(from) + " + " + event);
    }

    /** 转换是否允许。 */
    public boolean can(S from, E event) {
        for (Transition<S, E> t : transitions()) {
            if (t.from() == from && t.event() == event) {
                return true;
            }
        }
        return false;
    }

    /** 是否终态。 */
    public boolean isTerminal(S status) {
        return status != null && status.terminal();
    }

    /** 是否可重试。 */
    public boolean isRetriable(S status) {
        return status != null && status.retriable();
    }

    /**
     * 自检（构造后可调用）：状态唯一、转换端点合法、存在终态、终态无出边。
     *
     * @throws IllegalStateException 不满足规范
     */
    public void validate() {
        Collection<S> all = states();
        if (all == null || all.isEmpty()) {
            throw new IllegalStateException("states() is empty");
        }
        long terminal = all.stream().filter(S::terminal).count();
        if (terminal == 0) {
            throw new IllegalStateException("no terminal state declared");
        }
        for (Transition<S, E> t : transitions()) {
            if (!all.contains(t.from()) || !all.contains(t.to())) {
                throw new IllegalStateException("transition endpoint not in states(): " + t);
            }
            if (t.from().terminal()) {
                throw new IllegalStateException("terminal state has outgoing transition: " + wire(t.from()));
            }
        }
        TaskLifecycleNorms.assertConforms(all);
    }

    private static String wire(TaskStatus s) {
        return s == null ? "null" : s.wire();
    }
}
