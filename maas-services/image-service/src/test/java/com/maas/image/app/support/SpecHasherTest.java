/*
 * AI-MaaS - AI Model as a Service Platform
 * Copyright (c) 2026 清如许 <solomonxu@163.com>
 * SPDX-License-Identifier: Apache-2.0
 */

package com.maas.image.app.support;

import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNotEquals;
import static org.junit.jupiter.api.Assertions.assertNotNull;

/** 规约规范化哈希（ADR-0012 F6）。 */
class SpecHasherTest {

    private final SpecHasher hasher = new SpecHasher();

    @Test
    void stableAcrossKeyOrderAndVolatileFields() {
        String a = "{\"name\":\"x\",\"steps\":[{\"run\":\"a\",\"name\":\"s1\"}],\"created_at\":\"2026-01-01\"}";
        String b = "{\"steps\":[{\"name\":\"s1\",\"run\":\"a\"}],\"name\":\"x\",\"updatedAt\":\"2026-02-02\"}";
        assertEquals(hasher.hash(a), hasher.hash(b));
    }

    @Test
    void metadataExcluded() {
        String a = "{\"name\":\"x\",\"metadata\":{\"labels\":{\"a\":\"1\"}}}";
        String b = "{\"name\":\"x\",\"metadata\":{\"labels\":{\"a\":\"2\"}}}";
        assertEquals(hasher.hash(a), hasher.hash(b));
        assertNotNull(hasher.hash(a));
    }

    @Test
    void contentDifferenceMatters() {
        assertNotEquals(hasher.hash("{\"name\":\"x\"}"), hasher.hash("{\"name\":\"y\"}"));
    }
}
