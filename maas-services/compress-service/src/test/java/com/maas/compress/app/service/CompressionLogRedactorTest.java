/*
 * AI-MaaS - AI Model as a Service Platform
 * Copyright (c) 2026 清如许 <solomonxu@163.com>
 * SPDX-License-Identifier: Apache-2.0
 */

package com.maas.compress.app.service;

import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;

/** 日志脱敏测试。 */
class CompressionLogRedactorTest {

    private final CompressionLogRedactor redactor = new CompressionLogRedactor();

    @Test
    void redactsCredentialsUriAndPaths() {
        String value = redactor.redact(
                "token=abc password:xyz s3://bucket/key /home/dev/model.safetensors");
        assertEquals("token=*** password=*** s3://*** [path]", value);
        assertFalse(value.contains("abc"));
        assertFalse(value.contains("bucket"));
        assertFalse(value.contains("/home/dev"));
    }
}
