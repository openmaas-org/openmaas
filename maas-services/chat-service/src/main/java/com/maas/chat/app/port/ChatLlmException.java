/*
 * AI-MaaS - AI Model as a Service Platform
 * Copyright (c) 2026 清如许 <solomonxu@163.com>
 * SPDX-License-Identifier: Apache-2.0
 */

package com.maas.chat.app.port;

/** LLM 调用异常。 */
public class ChatLlmException extends RuntimeException {

    private final boolean notConfigured;

    public ChatLlmException(String message) {
        this(message, false);
    }

    public ChatLlmException(String message, boolean notConfigured) {
        super(message);
        this.notConfigured = notConfigured;
    }

    public ChatLlmException(String message, Throwable cause) {
        super(message, cause);
        this.notConfigured = false;
    }

    public boolean isNotConfigured() {
        return notConfigured;
    }
}
