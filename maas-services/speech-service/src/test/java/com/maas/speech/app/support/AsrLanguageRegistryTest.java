/*
 * AI-MaaS - AI Model as a Service Platform
 * Copyright (c) 2026 清如许 <solomonxu@163.com>
 * SPDX-License-Identifier: Apache-2.0
 */

package com.maas.speech.app.support;

import com.fasterxml.jackson.databind.ObjectMapper;
import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertNull;

/** ASR 语言注册表：服务、别名、自动识别。 */
class AsrLanguageRegistryTest {

    private final AsrLanguageRegistry registry = new AsrLanguageRegistry(new ObjectMapper());

    @Test
    void exposesNewLanguageServices() {
        assertEquals(42, registry.services().size());
        assertEquals("ja", registry.resolve("ja-JP").language());
        assertEquals("ko", registry.resolve("ko_KR").language());
        assertEquals("yue", registry.resolve("zh-yue").language());
        assertEquals("auto", registry.resolve("AUTO").language());
        assertEquals("ru", registry.resolve("ru-RU").language());
    }

    @Test
    void hidesProblemLanguagesFromCatalogOnly() {
        assertEquals(40, registry.visibleServices().size());
        assertFalse(registry.visibleServices().stream()
                .anyMatch(service -> "bn".equals(service.language())
                        || "te".equals(service.language())));
        assertEquals("bn", registry.resolve("bn").language());
        assertEquals("te", registry.resolve("te").language());
    }

    @Test
    void rejectsUnsupportedLanguage() {
        assertNull(registry.resolve("xx"));
    }

    @Test
    void newLanguagesStartDegraded() {
        assertEquals("degraded", registry.resolve("ja").status());
        assertEquals("degraded", registry.resolve("ko").status());
        assertEquals("degraded", registry.resolve("yue").status());
        assertNotNull(registry.resolve("zh-CN"));
    }
}
