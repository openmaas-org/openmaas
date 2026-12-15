/*
 * AI-MaaS - AI Model as a Service Platform
 * Copyright (c) 2026 清如许 <solomonxu@163.com>
 * SPDX-License-Identifier: Apache-2.0
 */

package com.maas.image.app.support;

import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

/** 重试分型与退避（ADR-0012 F5）。 */
class BuildRetryPolicyTest {

    private final BuildRetryPolicy policy = new BuildRetryPolicy(1000, 8000, 0.0);

    @Test
    void classifyFatalVsRetryable() {
        assertEquals("fatal", policy.classify("INVALID_SPEC", null));
        assertEquals("fatal", policy.classify("QUOTA_EXCEEDED", "quota"));
        assertEquals("retryable", policy.classify("BUILD_FAILED", "network reset"));
        assertEquals("retryable", policy.classify("TIMEOUT", "phase=building"));
    }

    @Test
    void backoffCapped() {
        assertEquals(1000, policy.backoffMs(0));
        assertEquals(2000, policy.backoffMs(1));
        assertTrue(policy.backoffMs(10) <= 8000);
    }
}
