/*
 * AI-MaaS - AI Model as a Service Platform
 * Copyright (c) 2026 清如许 <solomonxu@163.com>
 * SPDX-License-Identifier: Apache-2.0
 */

package com.maas.image.domain.entity;

import com.maas.image.domain.vo.BuildEvent;
import com.maas.image.domain.vo.BuildStatus;

import java.util.Map;

/**
 * 构建任务状态机（ADR-0012）：唯一合法转换表 + 守卫。
 *
 * <p>domain 层，无框架依赖。所有状态写入必须经此判定。</p>
 */
public final class BuildTaskStateMachine {

    private BuildTaskStateMachine() {
    }

    /** 合法转换表：(from, event) → to。 */
    private static final Map<String, BuildStatus> TRANSITIONS = Map.ofEntries(
            Map.entry(key(BuildStatus.PENDING, BuildEvent.ACCEPT), BuildStatus.QUEUED),
            Map.entry(key(BuildStatus.PENDING, BuildEvent.REJECT), BuildStatus.ABANDONED),
            Map.entry(key(BuildStatus.PENDING, BuildEvent.RESOURCE_ACQUIRED), BuildStatus.RUNNING),
            Map.entry(key(BuildStatus.PENDING, BuildEvent.CANCEL), BuildStatus.CANCELLED),
            Map.entry(key(BuildStatus.QUEUED, BuildEvent.RESOURCE_ACQUIRED), BuildStatus.RUNNING),
            Map.entry(key(BuildStatus.QUEUED, BuildEvent.CANCEL), BuildStatus.CANCELLED),
            Map.entry(key(BuildStatus.RUNNING, BuildEvent.PUSH_OK), BuildStatus.SUCCEEDED),
            Map.entry(key(BuildStatus.RUNNING, BuildEvent.BUILD_FAIL), BuildStatus.FAILED),
            Map.entry(key(BuildStatus.RUNNING, BuildEvent.TIMEOUT), BuildStatus.FAILED),
            Map.entry(key(BuildStatus.RUNNING, BuildEvent.CANCEL), BuildStatus.CANCELLED),
            Map.entry(key(BuildStatus.FAILED, BuildEvent.RETRY), BuildStatus.PENDING),
            Map.entry(key(BuildStatus.FAILED, BuildEvent.RETRY_EXHAUSTED), BuildStatus.ABANDONED),
            Map.entry(key(BuildStatus.FAILED, BuildEvent.CANCEL), BuildStatus.CANCELLED),
            Map.entry(key(BuildStatus.ABANDONED, BuildEvent.REVIVE), BuildStatus.PENDING)
    );

    private static String key(BuildStatus from, BuildEvent event) {
        return from.wire() + ":" + event.name();
    }

    /** 目标状态；非法转换返回 null。 */
    public static BuildStatus target(BuildStatus from, BuildEvent event) {
        if (from == null) {
            return null;
        }
        return TRANSITIONS.get(key(from, event));
    }

    /** 只读转换列表（单一事实源，供可视化）。 */
    public static java.util.List<Transition> transitions() {
        java.util.List<Transition> out = new java.util.ArrayList<>();
        TRANSITIONS.forEach((k, to) -> {
            int i = k.indexOf(':');
            out.add(new Transition(k.substring(0, i), k.substring(i + 1), to.wire()));
        });
        return out;
    }

    /** 状态列表（含角色类型，供可视化配色）。 */
    public static java.util.List<State> states() {
        java.util.List<State> out = new java.util.ArrayList<>();
        for (BuildStatus s : BuildStatus.values()) {
            String type = switch (s) {
                case PENDING -> "initial";
                case SUCCEEDED -> "success";
                case FAILED -> "error";
                case ABANDONED, CANCELLED -> "terminal";
                default -> "working";
            };
            out.add(new State(s.wire(), type));
        }
        return out;
    }

    /** 转换。 */
    public record Transition(String from, String event, String to) {
    }

    /** 状态（wire + 角色类型）。 */
    public record State(String wire, String type) {
    }

    /** 是否合法转换。 */
    public static boolean can(BuildStatus from, BuildEvent event) {
        return target(from, event) != null;
    }

    /**
     * 校验并返回目标状态；非法转换抛异常（幂等同态由调用方先判定）。
     *
     * @param from  当前状态
     * @param event 事件
     * @return 目标状态
     */
    public static BuildStatus require(BuildStatus from, BuildEvent event) {
        BuildStatus to = target(from, event);
        if (to == null) {
            throw new IllegalStateException("非法构建状态转换: " + from + " + " + event);
        }
        return to;
    }
}
