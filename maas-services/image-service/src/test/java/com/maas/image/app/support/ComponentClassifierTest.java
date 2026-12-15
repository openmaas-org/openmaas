/*
 * AI-MaaS - AI Model as a Service Platform
 * Copyright (c) 2026 清如许 <solomonxu@163.com>
 * SPDX-License-Identifier: Apache-2.0
 */

package com.maas.image.app.support;

import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertArrayEquals;

/** 构件分类。 */
class ComponentClassifierTest {

    @Test
    void classify() {
        assertArrayEquals(new String[]{"deb", "os"}, ComponentClassifier.classify("pkg:deb/openssl@3.0.1", null));
        assertArrayEquals(new String[]{"python", "language"}, ComponentClassifier.classify("pkg:pypi/torch@2.4.0", null));
        assertArrayEquals(new String[]{"node", "language"}, ComponentClassifier.classify("pkg:npm/express@4", null));
        assertArrayEquals(new String[]{"java", "language"}, ComponentClassifier.classify("pkg:maven/org.x/y@1", null));
        assertArrayEquals(new String[]{"other", "application"}, ComponentClassifier.classify(null, "library"));
    }
}
