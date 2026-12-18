/*
 * AI-MaaS - AI Model as a Service Platform
 * Copyright (c) 2026 清如许 <solomonxu@163.com>
 * SPDX-License-Identifier: Apache-2.0
 */

package com.maas.serving.app.support;

import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.security.SecureRandom;
import java.util.Base64;

/**
 * 端点 API Key 生成与校验。
 *
 * <p>分层：app/support。明文只返回一次；数据库仅存 SHA-256 hex。</p>
 */
public final class ApiKeySupport {

    private static final SecureRandom RANDOM = new SecureRandom();
    private static final String PREFIX = "maas_";
    private static final String OPENAI_PREFIX = "sk-maas_";

    private ApiKeySupport() {
    }

    /** 生成新端点 Key（明文）。 */
    public static String generate() {
        return generate(PREFIX);
    }

    /** 生成租户级 OpenAI 兼容入口 Key（明文）。 */
    public static String generateOpenAi() {
        return generate(OPENAI_PREFIX);
    }

    private static String generate(String prefix) {
        byte[] bytes = new byte[32];
        RANDOM.nextBytes(bytes);
        return prefix + Base64.getUrlEncoder().withoutPadding().encodeToString(bytes);
    }

    /** 展示前缀（不含完整密钥）。 */
    public static String prefix(String key) {
        if (key == null) {
            return "";
        }
        int len = Math.min(key.length(), 13);
        return key.substring(0, len);
    }

    /** SHA-256 hex。 */
    public static String hash(String key) {
        try {
            MessageDigest digest = MessageDigest.getInstance("SHA-256");
            byte[] out = digest.digest(key.getBytes(StandardCharsets.UTF_8));
            StringBuilder hex = new StringBuilder(out.length * 2);
            for (byte b : out) {
                hex.append(String.format("%02x", b));
            }
            return hex.toString();
        } catch (Exception ex) {  // noqa: BLE001 - SHA-256 必然存在
            throw new IllegalStateException("SHA-256 unavailable", ex);
        }
    }

    /** 常量时间比较。 */
    public static boolean matches(String raw, String storedHash) {
        if (raw == null || raw.isBlank() || storedHash == null || storedHash.isBlank()) {
            return false;
        }
        return MessageDigest.isEqual(hash(raw).getBytes(StandardCharsets.UTF_8),
                storedHash.getBytes(StandardCharsets.UTF_8));
    }
}
