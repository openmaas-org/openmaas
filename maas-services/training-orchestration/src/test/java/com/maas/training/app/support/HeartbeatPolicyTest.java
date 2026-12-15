/*
 * AI-MaaS - AI Model as a Service Platform
 * Copyright (c) 2026 清如许 <solomonxu@163.com>
 * SPDX-License-Identifier: Apache-2.0
 */

package com.maas.training.app.support;

import org.junit.jupiter.api.Test;

import java.util.Map;

import static org.junit.jupiter.api.Assertions.assertEquals;

/** 静默超时策略：默认 + 按相位差异化。 */
class HeartbeatPolicyTest {

    private HeartbeatPolicy policy() {
        HeartbeatPolicy policy = new HeartbeatPolicy();
        policy.setDefaultSeconds(900);
        policy.setMinSeconds(60);
        policy.setMaxSeconds(3600);
        policy.setPhases(Map.of("upload", 1800L));
        return policy;
    }

    @Test
    void defaultAndPhaseOverride() {
        HeartbeatPolicy policy = policy();
        assertEquals(900, policy.timeout(null).getSeconds());
        assertEquals(900, policy.timeout("unknown").getSeconds());
        assertEquals(1800, policy.timeout("upload").getSeconds());
    }

    @Test
    void clampsAndJobOverride() {
        HeartbeatPolicy policy = policy();
        assertEquals(60, policy.timeoutSeconds(10, null));          // 低于下限
        assertEquals(3600, policy.timeoutSeconds(999999, null));    // 高于上限
        assertEquals(120, policy.timeoutSeconds(120, "train"));     // 作业级覆盖优先
        assertEquals(900, policy.timeoutSeconds(0, null));          // 非正回退默认
    }

    @Test
    void nonPositiveDefaultFallsBack() {
        HeartbeatPolicy policy = new HeartbeatPolicy();
        policy.setDefaultSeconds(0);
        policy.setMinSeconds(60);
        policy.setMaxSeconds(3600);
        assertEquals(900, policy.timeout(null).getSeconds());       // 兜底 900
    }
}
