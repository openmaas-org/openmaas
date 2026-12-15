/*
 * AI-MaaS - AI Model as a Service Platform
 * Copyright (c) 2026 清如许 <solomonxu@163.com>
 * SPDX-License-Identifier: Apache-2.0
 */

package com.maas.training.app.support;

/**
 * 状态转换触发者上下文（ADR-0009 P6）：供审计标注 actor。
 *
 * <p>分层：app/support。默认 {@code system}。</p>
 */
public final class JobTransitionContext {

    private static final ThreadLocal<String> ACTOR = new ThreadLocal<>();

    private JobTransitionContext() {
    }

    /** 当前 actor（缺省 system）。 */
    public static String actor() {
        String value = ACTOR.get();
        return value == null || value.isBlank() ? "system" : value;
    }

    /** 执行期间设置 actor。 */
    public static <T> T as(String actor, java.util.function.Supplier<T> action) {
        String previous = ACTOR.get();
        ACTOR.set(actor);
        try {
            return action.get();
        } finally {
            if (previous == null) {
                ACTOR.remove();
            } else {
                ACTOR.set(previous);
            }
        }
    }
}
