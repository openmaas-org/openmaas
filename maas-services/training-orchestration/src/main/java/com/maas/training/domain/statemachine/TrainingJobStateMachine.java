/*
 * AI-MaaS - AI Model as a Service Platform
 * Copyright (c) 2026 清如许 <solomonxu@163.com>
 * SPDX-License-Identifier: Apache-2.0
 */

package com.maas.training.domain.statemachine;

import com.maas.training.domain.vo.JobStatus;

import java.util.Map;
import java.util.Set;

/**
 * 训练任务状态机（ADR-0009）：集中定义合法转换与幂等语义。
 *
 * <p>分层：domain。规则：</p>
 * <ul>
 *   <li>同态视为幂等 no-op（{@link #canTransition} 返回 true）；</li>
 *   <li>非法转换由 {@link #assertTransition} 抛 {@link IllegalStateException}；</li>
 *   <li>终态为 SUCCEEDED / CANCELLED（ABANDONED 待 P2 引入）。</li>
 * </ul>
 */
public final class TrainingJobStateMachine {

    /** 合法转换表（不含同态；同态由 canTransition 直接放行）。 */
    private static final Map<JobStatus, Set<JobStatus>> ALLOWED = Map.of(
            JobStatus.PENDING, Set.of(JobStatus.QUEUED, JobStatus.RUNNING, JobStatus.SUCCEEDED, JobStatus.FAILED, JobStatus.CANCELLED),
            JobStatus.QUEUED, Set.of(JobStatus.RUNNING, JobStatus.FAILED, JobStatus.CANCELLED),
            JobStatus.RUNNING, Set.of(JobStatus.PAUSED, JobStatus.SUCCEEDED, JobStatus.FAILED, JobStatus.CANCELLED),
            JobStatus.PAUSED, Set.of(JobStatus.RUNNING, JobStatus.QUEUED, JobStatus.SUCCEEDED, JobStatus.FAILED, JobStatus.CANCELLED),
            JobStatus.FAILED, Set.of(JobStatus.QUEUED, JobStatus.ABANDONED, JobStatus.CANCELLED),
            JobStatus.ABANDONED, Set.of(JobStatus.QUEUED),
            JobStatus.SUCCEEDED, Set.of(),
            JobStatus.CANCELLED, Set.of());

    private TrainingJobStateMachine() {
    }

    /**
     * 是否允许从 from 转换到 to（同态=幂等，允许）。
     *
     * @param from 源状态
     * @param to   目标状态
     * @return 允许返回 true
     */
    public static boolean canTransition(JobStatus from, JobStatus to) {
        if (from == null || to == null) {
            return false;
        }
        if (from == to) {
            return true;
        }
        return ALLOWED.getOrDefault(from, Set.of()).contains(to);
    }

    /**
     * 断言转换合法，否则抛异常。
     *
     * @param from 源状态
     * @param to   目标状态
     * @throws IllegalStateException 非法转换
     */
    public static void assertTransition(JobStatus from, JobStatus to) {
        if (!canTransition(from, to)) {
            throw new IllegalStateException("illegal training job transition: " + from + " -> " + to);
        }
    }

    /**
     * 推断转换原因码（ADR-0009 P5）。
     *
     * @param from         源状态
     * @param to           目标状态
     * @param errorMessage 失败信息（可空）
     * @return 原因码
     */
    public static String reasonFor(JobStatus from, JobStatus to, String errorMessage) {
        if (to == JobStatus.CANCELLED) {
            return "cancel";
        }
        if (to == JobStatus.PAUSED) {
            return "pause";
        }
        if (to == JobStatus.SUCCEEDED) {
            return "succeeded";
        }
        if (to == JobStatus.ABANDONED) {
            return code(errorMessage, "abandoned");
        }
        if (to == JobStatus.FAILED) {
            return code(errorMessage, "failed");
        }
        if (to == JobStatus.QUEUED) {
            if (from == JobStatus.FAILED) {
                return "retry";
            }
            return from == JobStatus.PAUSED ? "resume" : "dispatch";
        }
        if (to == JobStatus.RUNNING) {
            return "start";
        }
        return "transition";
    }

    /** 取错误信息首个原因码（冒号/空白前，截断 64）。 */
    private static String code(String errorMessage, String fallback) {
        if (errorMessage == null || errorMessage.isBlank()) {
            return fallback;
        }
        String trimmed = errorMessage.trim();
        int idx = trimmed.length();
        for (int i = 0; i < trimmed.length(); i++) {
            char c = trimmed.charAt(i);
            if (c == ':' || c == ' ') {
                idx = i;
                break;
            }
        }
        String token = trimmed.substring(0, Math.min(idx, 64));
        return token.isBlank() ? fallback : token;
    }

    /**
     * 是否终态。
     *
     * @param status 状态
     * @return 终态返回 true
     */
    public static boolean isTerminal(JobStatus status) {
        return status == JobStatus.SUCCEEDED || status == JobStatus.CANCELLED || status == JobStatus.ABANDONED;
    }
}
