/*
 * AI-MaaS - AI Model as a Service Platform
 * Copyright (c) 2026 清如许 <solomonxu@163.com>
 * SPDX-License-Identifier: Apache-2.0
 */

package com.maas.gateway.security;

import com.maas.gateway.config.RateLimitProperties;
import org.junit.jupiter.api.Test;

import java.util.List;

import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

/** 限流排除与窗口桶键测试。 */
class RateLimitGlobalFilterTest {

    private RateLimitGlobalFilter filter() {
        RateLimitProperties props = new RateLimitProperties();
        props.setExcludePaths(List.of("/ws/", "/actuator", "/internal"));
        return new RateLimitGlobalFilter(props, null);
    }

    @Test
    void websocketAndInternalExcluded() {
        RateLimitGlobalFilter f = filter();
        assertTrue(f.isExcluded("/ws/node-agent"));
        assertTrue(f.isExcluded("/ws/containers/exec"));
        assertTrue(f.isExcluded("/actuator/health"));
        assertTrue(f.isExcluded("/internal/images/metrics"));
        assertFalse(f.isExcluded("/api/v1/base-models"));
    }

    @Test
    void defaultExcludesLongLivedAndInternal() {
        // 原则：默认不得限流 /ws、/actuator、/internal
        RateLimitGlobalFilter f = new RateLimitGlobalFilter(new RateLimitProperties(), null);
        assertTrue(f.isExcluded("/ws/node-agent"));
        assertTrue(f.isExcluded("/actuator/health"));
        assertTrue(f.isExcluded("/internal/images/metrics"));
        assertFalse(f.isExcluded("/api/v1/nodes"));
    }

    @Test
    void keyContainsWindowBucket() {
        RateLimitGlobalFilter f = filter();
        String k1 = f.rateLimitKey("1.2.3.4", "/api/v1/nodes", 100);
        String k2 = f.rateLimitKey("1.2.3.4", "/api/v1/nodes", 101);
        assertTrue(k1.endsWith(":100"));
        assertTrue(k2.endsWith(":101"));
        assertFalse(k1.equals(k2));
    }
}
