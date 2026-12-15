/*
 * AI-MaaS - AI Model as a Service Platform
 * Copyright (c) 2026 清如许 <solomonxu@163.com>
 * SPDX-License-Identifier: Apache-2.0
 */

package com.maas.assistant.app.support;

import com.maas.common.core.error.ErrorCode;
import com.maas.common.core.exception.BizException;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Component;

import javax.crypto.Cipher;
import javax.crypto.SecretKey;
import javax.crypto.SecretKeyFactory;
import javax.crypto.spec.GCMParameterSpec;
import javax.crypto.spec.PBEKeySpec;
import javax.crypto.spec.SecretKeySpec;
import java.nio.charset.StandardCharsets;
import java.security.SecureRandom;
import java.util.Base64;

/**
 * API Key 加解密（AES-GCM）。
 *
 * <p>分层：app/support。密钥由 {@code MAAS_ASSISTANT_SECRET} 经 PBKDF2 派生；
 * 密文格式 Base64(IV(12) + cipher)。密钥未配置时禁用加密（禁止保存密钥）。</p>
 */
@Component
public class SecretCipher {

    private static final String ALGORITHM = "AES";
    private static final String TRANSFORMATION = "AES/GCM/NoPadding";
    private static final int IV_LENGTH = 12;
    private static final int TAG_BITS = 128;
    private static final int PBKDF2_ITERATIONS = 65536;
    private static final int KEY_BITS = 256;
    private static final byte[] SALT = "maas-assistant-v1".getBytes(StandardCharsets.UTF_8);

    private final boolean enabled;
    private final SecretKey key;
    private final SecureRandom random = new SecureRandom();

    public SecretCipher(@Value("${maas.assistant.secret:}") String secret) {
        this.enabled = secret != null && !secret.isBlank();
        this.key = this.enabled ? derive(secret) : null;
    }

    /** 是否已配置密钥。 */
    public boolean isEnabled() {
        return enabled;
    }

    /**
     * 加密明文。
     *
     * @param plain 明文，可空
     * @return Base64 密文；为空返回 null
     * @throws BizException 未配置密钥 40000
     */
    public String encrypt(String plain) {
        if (plain == null || plain.isEmpty()) {
            return null;
        }
        if (!enabled) {
            throw new BizException(ErrorCode.INVALID_PARAM, "未配置加密密钥（MAAS_ASSISTANT_SECRET），禁止保存密钥");
        }
        try {
            byte[] iv = new byte[IV_LENGTH];
            random.nextBytes(iv);
            Cipher cipher = Cipher.getInstance(TRANSFORMATION);
            cipher.init(Cipher.ENCRYPT_MODE, key, new GCMParameterSpec(TAG_BITS, iv));
            byte[] encrypted = cipher.doFinal(plain.getBytes(StandardCharsets.UTF_8));
            byte[] out = new byte[iv.length + encrypted.length];
            System.arraycopy(iv, 0, out, 0, iv.length);
            System.arraycopy(encrypted, 0, out, iv.length, encrypted.length);
            return Base64.getEncoder().encodeToString(out);
        } catch (Exception ex) {
            throw new BizException(ErrorCode.INVALID_PARAM, "密钥加密失败");
        }
    }

    /**
     * 解密密文。
     *
     * @param cipherText Base64 密文，可空
     * @return 明文；为空或密钥未配置返回 null
     */
    public String decrypt(String cipherText) {
        if (cipherText == null || cipherText.isEmpty() || !enabled) {
            return null;
        }
        try {
            byte[] raw = Base64.getDecoder().decode(cipherText);
            byte[] iv = new byte[IV_LENGTH];
            System.arraycopy(raw, 0, iv, 0, IV_LENGTH);
            Cipher cipher = Cipher.getInstance(TRANSFORMATION);
            cipher.init(Cipher.DECRYPT_MODE, key, new GCMParameterSpec(TAG_BITS, iv));
            byte[] plain = cipher.doFinal(raw, IV_LENGTH, raw.length - IV_LENGTH);
            return new String(plain, StandardCharsets.UTF_8);
        } catch (Exception ex) {
            return null;
        }
    }

    private static SecretKey derive(String secret) {
        try {
            SecretKeyFactory factory = SecretKeyFactory.getInstance("PBKDF2WithHmacSHA256");
            PBEKeySpec spec = new PBEKeySpec(secret.toCharArray(), SALT, PBKDF2_ITERATIONS, KEY_BITS);
            return new SecretKeySpec(factory.generateSecret(spec).getEncoded(), ALGORITHM);
        } catch (Exception ex) {
            throw new IllegalStateException("init SecretCipher failed", ex);
        }
    }
}
