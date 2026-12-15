/*
 * AI-MaaS - AI Model as a Service Platform
 * Copyright (c) 2026 清如许 <solomonxu@163.com>
 * SPDX-License-Identifier: Apache-2.0
 */

package com.maas.chat.app.service;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.maas.chat.adapter.web.dto.ChatCapabilitiesView;
import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

/** 对话能力探测单元测试。 */
class ChatCapabilitiesServiceTest {

    @Test
    void disabledCapabilitiesDoNotProbeDownstream() {
        ChatCapabilitiesService service = new ChatCapabilitiesService(
                true, true, "external", false, false,
                "http://127.0.0.1:1", "http://127.0.0.1:1", "http://127.0.0.1:1",
                "http://127.0.0.1:1", new ObjectMapper());

        ChatCapabilitiesView view = service.snapshot();

        assertEquals("chat", view.app());
        assertEquals("m0a", view.phase());
        assertTrue(view.enabled());
        assertTrue(view.demoEnabled());
        assertEquals("external", view.llmProvider());
        assertFalse(view.asr().status().equals("available"));
        assertEquals("DISABLED", view.asr().reason());
        assertEquals("DISABLED", view.tts().reason());
        assertEquals("DISABLED", view.imagegen().reason());
    }
}
