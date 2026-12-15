/*
 * AI-MaaS - AI Model as a Service Platform
 * Copyright (c) 2026 清如许 <solomonxu@163.com>
 * SPDX-License-Identifier: Apache-2.0
 */

package com.maas.chat.app.service;

import org.junit.jupiter.api.Test;

import java.util.List;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

/** TTS 文本分段单元测试。 */
class ChatSpeechServiceTest {

    @Test
    void keepsShortSentencesTogether() {
        List<String> parts = ChatSpeechService.splitForTts("第一句话。第二句话。");

        assertEquals(1, parts.size());
        assertEquals("第一句话。第二句话。", parts.get(0));
    }

    @Test
    void splitsAtSentenceBoundaryInsteadOfMidSentence() {
        String text = "甲".repeat(100) + "。" + "乙".repeat(100) + "。";

        List<String> parts = ChatSpeechService.splitForTts(text);

        assertEquals(2, parts.size());
        assertTrue(parts.get(0).endsWith("。"));
        assertTrue(parts.get(1).endsWith("。"));
    }
}
