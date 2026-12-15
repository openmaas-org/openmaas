/*
 * AI-MaaS - AI Model as a Service Platform
 * Copyright (c) 2026 清如许 <solomonxu@163.com>
 * SPDX-License-Identifier: Apache-2.0
 */

package com.maas.common.mybatis;

import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNull;

/** 搜索关键词处理测试。 */
class SearchTextTest {

    @Test
    void blankKeywordReturnsNull() {
        assertNull(SearchText.contains(null));
        assertNull(SearchText.contains("   "));
    }

    @Test
    void escapesLikeWildcards() {
        assertEquals("%100\\%%", SearchText.contains("100%"));
        assertEquals("%a\\_b%", SearchText.contains("a_b"));
        assertEquals("%a\\\\b%", SearchText.contains("a\\b"));
    }

    @Test
    void trimsAndLimitsLength() {
        assertEquals("%qwen%", SearchText.contains("  qwen  "));
        assertEquals(202, SearchText.contains("x".repeat(500)).length());
    }
}
