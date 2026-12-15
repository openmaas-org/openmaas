/*
 * AI-MaaS - AI Model as a Service Platform
 * Copyright (c) 2026 清如许 <solomonxu@163.com>
 * SPDX-License-Identifier: Apache-2.0
 */

package com.maas.assistant.app.support;

import com.maas.common.core.exception.BizException;
import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotEquals;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * 密钥加解密与脱敏单测。
 */
class SecretCipherTest {

    @Test
    void encryptDecryptRoundTrip() {
        SecretCipher cipher = new SecretCipher("test-secret");
        assertTrue(cipher.isEnabled());
        String plain = "sk-1234567890abcdef";
        String encrypted = cipher.encrypt(plain);
        assertNotEquals(plain, encrypted);
        assertEquals(plain, cipher.decrypt(encrypted));
        // 同一明文两次密文不同（随机 IV）
        assertNotEquals(encrypted, cipher.encrypt(plain));
        assertNull(cipher.encrypt(null));
    }

    @Test
    void blankSecretDisablesEncryption() {
        SecretCipher cipher = new SecretCipher("");
        assertFalse(cipher.isEnabled());
        assertThrows(BizException.class, () -> cipher.encrypt("sk-x"));
        assertNull(cipher.decrypt("whatever"));
    }

    @Test
    void maskSensitiveText() {
        String masked = SensitiveMasker.mask("api_key=sk-abc123, password: p@ss, token=\"t0ken\"");
        assertFalse(masked.contains("sk-abc123"));
        assertFalse(masked.contains("p@ss"));
        assertFalse(masked.contains("t0ken"));
        assertTrue(masked.contains("***"));
    }

    @Test
    void maskApiKeyKeepsEnds() {
        assertEquals("sk-a****cdef", SensitiveMasker.maskApiKey("sk-abcdefcdef"));
        assertEquals("****", SensitiveMasker.maskApiKey("short"));
        assertEquals("", SensitiveMasker.maskApiKey(null));
    }
}
