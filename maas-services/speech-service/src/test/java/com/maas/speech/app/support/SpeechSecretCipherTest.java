/*
 * AI-MaaS - AI Model as a Service Platform
 * Copyright (c) 2026 清如许 <solomonxu@163.com>
 * SPDX-License-Identifier: Apache-2.0
 */

package com.maas.speech.app.support;

import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotEquals;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

/** TTS 原文加解密单元测试。 */
class SpeechSecretCipherTest {

    @Test
    void encryptAndDecrypt() {
        SpeechSecretCipher cipher = new SpeechSecretCipher("test-secret");
        String encrypted = cipher.encrypt("这是要合成的原始文本");

        assertTrue(cipher.isEnabled());
        assertNotEquals("这是要合成的原始文本", encrypted);
        assertEquals("这是要合成的原始文本", cipher.decrypt(encrypted));
    }

    @Test
    void disabledCipherDoesNotPersistText() {
        SpeechSecretCipher cipher = new SpeechSecretCipher("");

        assertFalse(cipher.isEnabled());
        assertNull(cipher.encrypt("原文"));
        assertNull(cipher.decrypt("invalid"));
    }
}
