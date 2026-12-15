package com.maas.common.task.lifecycle;

/**
 * 状态转换定义。
 *
 * @param from  原状态
 * @param event 事件
 * @param to    目标状态
 * @param <S>   状态枚举
 * @param <E>   事件枚举
 */
public record Transition<S extends Enum<S> & TaskStatus, E extends Enum<E>>(S from, E event, S to) {
}
