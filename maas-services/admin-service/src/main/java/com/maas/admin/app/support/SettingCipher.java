/*
 * AI-MaaS - AI Model as a Service Platform
 * Copyright (c) 2026 清如许 <solomonxu@163.com>
 * SPDX-License-Identifier: Apache-2.0
 */

package com.maas.admin.app.support;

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
 * 系统设置敏感值加解密（AES-GCM）。
 *
 * <p>分层：app/support。密钥来自 {@code MAAS_ADMIN_SECRET}（缺省回退 {@code MAAS_ASSISTANT_SECRET}）。</p>
 */
@Component
public class SettingCipher {

    private static final int IV_LENGTH = 12;
    private static final int TAG_BITS = 128;
    private static final int PBKDF2_ITERATIONS = 65536;
    private static final int KEY_BITS = 256;
    private static final byte[] SALT = "maas-admin-v1".getBytes(StandardCharsets.UTF_8);

    private final boolean enabled;
    private final SecretKey key;
    private final SecureRandom random = new SecureRandom();

    public SettingCipher(@Value("${maas.admin.secret:}") String secret) {
        this.enabled = secret != null && !secret.isBlank();
        this.key = this.enabled ? derive(secret) : null;
    }

    /** 是否已配置密钥。 */
    public boolean isEnabled() {
        return enabled;
    }

    /** 加密。 */
    public String encrypt(String plain) {
        if (plain == null || plain.isEmpty()) {
            return null;
        }
        if (!enabled) {
            throw new BizException(ErrorCode.INVALID_PARAM, "未配置加密密钥（MAAS_ADMIN_SECRET），禁止保存敏感设置");
        }
        try {
            byte[] iv = new byte[IV_LENGTH];
            random.nextBytes(iv);
            Cipher cipher = Cipher.getInstance("AES/GCM/NoPadding");
            cipher.init(Cipher.ENCRYPT_MODE, key, new GCMParameterSpec(TAG_BITS, iv));
            byte[] encrypted = cipher.doFinal(plain.getBytes(StandardCharsets.UTF_8));
            byte[] out = new byte[iv.length + encrypted.length];
            System.arraycopy(iv, 0, out, 0, iv.length);
            System.arraycopy(encrypted, 0, out, iv.length, encrypted.length);
            return Base64.getEncoder().encodeToString(out);
        } catch (Exception ex) {
            throw new BizException(ErrorCode.INVALID_PARAM, "敏感设置加密失败");
        }
    }

    /** 解密；为空或未配置返回 null。 */
    public String decrypt(String cipherText) {
        if (cipherText == null || cipherText.isEmpty() || !enabled) {
            return null;
        }
        try {
            byte[] raw = Base64.getDecoder().decode(cipherText);
            byte[] iv = new byte[IV_LENGTH];
            System.arraycopy(raw, 0, iv, 0, IV_LENGTH);
            Cipher cipher = Cipher.getInstance("AES/GCM/NoPadding");
            cipher.init(Cipher.DECRYPT_MODE, key, new GCMParameterSpec(TAG_BITS, iv));
            return new String(cipher.doFinal(raw, IV_LENGTH, raw.length - IV_LENGTH),
                    StandardCharsets.UTF_8);
        } catch (Exception ex) {
            return null;
        }
    }

    private static SecretKey derive(String secret) {
        try {
            SecretKeyFactory factory = SecretKeyFactory.getInstance("PBKDF2WithHmacSHA256");
            PBEKeySpec spec = new PBEKeySpec(secret.toCharArray(), SALT, PBKDF2_ITERATIONS, KEY_BITS);
            return new SecretKeySpec(factory.generateSecret(spec).getEncoded(), "AES");
        } catch (Exception ex) {
            throw new IllegalStateException("init SettingCipher failed", ex);
        }
    }
}
