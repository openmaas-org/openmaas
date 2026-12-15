/*
 * AI-MaaS - AI Model as a Service Platform
 * Copyright (c) 2026 清如许 <solomonxu@163.com>
 * SPDX-License-Identifier: Apache-2.0
 */

package com.maas.node.domain.statemachine;

import com.maas.common.core.error.ErrorCode;
import com.maas.common.core.exception.BizException;

import java.util.ArrayList;
import java.util.List;
import java.util.Set;

/** 组件状态机：动作 × 当前状态 → 目标状态（非法转换拒绝）。 */
public final class ComponentStateMachine {

    public static final String PENDING = "pending";
    public static final String DEPLOYING = "deploying";
    public static final String RUNNING = "running";
    public static final String STOPPED = "stopped";
    public static final String STOPPING = "stopping";
    public static final String FAILED = "failed";
    public static final String UNKNOWN = "unknown";
    public static final String REMOVED = "removed";

    private static final Set<String> ACTIVE = Set.of(RUNNING, DEPLOYING);
    private static final Set<String> RESTARTABLE = Set.of(RUNNING, STOPPED, FAILED, UNKNOWN);
    private static final Set<String> REMOVABLE = Set.of(PENDING, DEPLOYING, RUNNING, STOPPED, STOPPING, FAILED, UNKNOWN);

    private ComponentStateMachine() {
    }

    /**
     * 计算目标状态。
     *
     * @param action  动作（start/stop/restart/upgrade/uninstall）
     * @param current 当前状态
     * @return 目标状态
     */
    public static String next(String action, String current) {
        String cur = current == null ? UNKNOWN : current;
        return switch (action) {
            case "start" -> {
                require(Set.of(STOPPED, FAILED, UNKNOWN).contains(cur), action, cur);
                yield DEPLOYING;
            }
            case "stop" -> {
                require(ACTIVE.contains(cur), action, cur);
                yield STOPPING;
            }
            case "restart", "retry", "upgrade" -> {
                require(RESTARTABLE.contains(cur), action, cur);
                yield DEPLOYING;
            }
            case "uninstall" -> {
                require(REMOVABLE.contains(cur), action, cur);
                yield REMOVED;
            }
            default -> throw new BizException(ErrorCode.INVALID_PARAM, "未知组件动作: " + action);
        };
    }

    /**
     * 计算当前组件可执行动作（供列表按钮/批量操作使用）。
     *
     * @param current    当前状态
     * @param nodeOnline 节点是否在线
     * @param job        是否一次性作业
     * @param builtin    是否平台预置（不可彻底删除）
     * @return 可执行动作
     */
    public static List<String> allowedActions(String current, boolean nodeOnline, boolean job,
                                              boolean builtin) {
        List<String> actions = new ArrayList<>();
        if (job) {
            if (!builtin) {
                actions.add("remove");
            }
            return actions;
        }
        if (builtin) {
            // 预置组件只有在非运行态（容器已不存在/已停止）时才允许清理记录。
            if (Set.of(STOPPED, FAILED, UNKNOWN).contains(current)) {
                actions.add("remove");
            }
            return actions;
        }
        if (nodeOnline) {
            if (allowed("start", current)) actions.add("start");
            if (allowed("stop", current)) actions.add("stop");
            if (allowed("restart", current)) actions.add("restart");
            if (allowed("uninstall", current)) actions.add("uninstall");
        }
        actions.add("remove");
        return actions;
    }

    /** 动作是否允许（供前端启用/禁用）。 */
    public static boolean allowed(String action, String current) {
        try {
            next(action, current);
            return true;
        } catch (BizException ex) {
            return false;
        }
    }

    private static void require(boolean ok, String action, String cur) {
        if (!ok) {
            throw new BizException(ErrorCode.INVALID_PARAM, "当前状态 " + cur + " 不允许执行 " + action);
        }
    }
}
