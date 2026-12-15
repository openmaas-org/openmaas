/*
 * AI-MaaS - AI Model as a Service Platform
 * Copyright (c) 2026 清如许 <solomonxu@163.com>
 * SPDX-License-Identifier: Apache-2.0
 */

package com.maas.node.app.service;

import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Service;

import java.security.SecureRandom;
import java.util.Map;
import java.util.concurrent.ConcurrentHashMap;

/**
 * 接入短码服务：8 位随机码 → 载荷映射，TTL 有效。
 *
 * <p>分层：app。无状态签名改为服务端存储（单实例内存映射；多实例可替换为 Redis）。
 * 字符集去除易混字符（0/O/1/I/L）；TTL 内可重复使用，便于重跑。</p>
 */
@Service
public class JoinCodeService {

    /** 去除易混字符的 base32 字符集（32 个）。 */
    private static final char[] ALPHABET = "23456789ABCDEFGHJKMNPQRSTUVWXYZ".toCharArray();
    private static final int CODE_LENGTH = 8;
    private static final SecureRandom RANDOM = new SecureRandom();

    private final long ttlSeconds;
    private final Map<String, Entry> codes = new ConcurrentHashMap<>();

    public JoinCodeService(@Value("${maas.node.join-ttl-seconds:600}") long ttlSeconds) {
        this.ttlSeconds = ttlSeconds;
    }

    /** 存储条目。 */
    private record Entry(Payload payload, long expiresAt) {
    }

    /** 结果：code 与过期时间（epoch 秒）。 */
    public record Issued(String code, long expiresAt) {
    }

    /** 有效载荷。 */
    public record Payload(String controlHost, String registry, String bootstrapToken, String scriptBase) {
    }

    /**
     * 签发 8 位接入码。
     *
     * @param payload 载荷
     * @return 码与过期时间
     */
    public Issued issue(Payload payload) {
        purgeExpired();
        long exp = System.currentTimeMillis() / 1000 + ttlSeconds;
        String code;
        do {
            code = randomCode();
        } while (codes.putIfAbsent(code, new Entry(payload, exp)) != null);
        return new Issued(code, exp);
    }

    /**
     * 校验并解析接入码。
     *
     * @param code 接入码
     * @return 载荷；无效/过期返回 null（TTL 内可重复使用）
     */
    public Payload verify(String code) {
        if (code == null || code.isBlank()) {
            return null;
        }
        Entry entry = codes.get(code.toUpperCase());
        if (entry == null) {
            return null;
        }
        if (entry.expiresAt() < System.currentTimeMillis() / 1000) {
            codes.remove(code.toUpperCase());
            return null;
        }
        return entry.payload();
    }

    private void purgeExpired() {
        long now = System.currentTimeMillis() / 1000;
        codes.entrySet().removeIf(e -> e.getValue().expiresAt() < now);
    }

    private static String randomCode() {
        StringBuilder sb = new StringBuilder(CODE_LENGTH);
        for (int i = 0; i < CODE_LENGTH; i++) {
            sb.append(ALPHABET[RANDOM.nextInt(ALPHABET.length)]);
        }
        return sb.toString();
    }
}
