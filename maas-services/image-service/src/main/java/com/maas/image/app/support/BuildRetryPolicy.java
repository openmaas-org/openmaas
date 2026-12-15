/*
 * AI-MaaS - AI Model as a Service Platform
 * Copyright (c) 2026 清如许 <solomonxu@163.com>
 * SPDX-License-Identifier: Apache-2.0
 */

package com.maas.image.app.support;

import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Component;

import java.util.concurrent.ThreadLocalRandom;

/** 构建失败分型与重试退避（ADR-0012）。 */
@Component
public class BuildRetryPolicy {

    /** 不可重试错误码/关键字（准入类）。 */
    private static final String[] FATAL_TOKENS = {
            "INVALID", "SPEC", "QUOTA", "WHITELIST", "PERMISSION", "CIRCULAR", "REJECT"
    };

    private final long baseMs;
    private final long maxMs;
    private final double jitter;

    public BuildRetryPolicy(
            @Value("${maas.image.build.retry.base-ms:30000}") long baseMs,
            @Value("${maas.image.build.retry.max-ms:300000}") long maxMs,
            @Value("${maas.image.build.retry.jitter:0.2}") double jitter) {
        this.baseMs = baseMs <= 0 ? 30000 : baseMs;
        this.maxMs = maxMs <= 0 ? 300000 : maxMs;
        this.jitter = Math.max(0, jitter);
    }

    /** 错误分型：retryable / fatal。 */
    public String classify(String errorCode, String message) {
        String text = ((errorCode == null ? "" : errorCode) + " " + (message == null ? "" : message)).toUpperCase();
        for (String token : FATAL_TOKENS) {
            if (text.contains(token)) {
                return "fatal";
            }
        }
        return "retryable";
    }

    /** 指数退避 + 抖动（毫秒）。 */
    public long backoffMs(int retryCount) {
        long exp = baseMs * (1L << Math.min(Math.max(retryCount, 0), 20));
        long capped = Math.min(exp, maxMs);
        double factor = 1.0 + (ThreadLocalRandom.current().nextDouble() * 2 - 1) * jitter;
        return Math.max(0, (long) (capped * factor));
    }
}
