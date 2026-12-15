/*
 * AI-MaaS - AI Model as a Service Platform
 * Copyright (c) 2026 清如许 <solomonxu@163.com>
 * SPDX-License-Identifier: Apache-2.0
 */

package com.maas.common.runtime.ws;

import com.fasterxml.jackson.annotation.JsonCreator;
import com.fasterxml.jackson.annotation.JsonValue;

import java.util.Arrays;

/**
 * WS 错误码（见 docs/protocol/ws-message-schema.json 的 errorCode）。
 */
public enum WsErrorCode {
    OK(1000, "OK", false),
    AUTH_FAILED(4001, "AUTH_FAILED", false),
    TOKEN_EXPIRED(4002, "TOKEN_EXPIRED", false),
    RUNTIME_TYPE_MISMATCH(4003, "RUNTIME_TYPE_MISMATCH", false),
    NODE_ALREADY_CONNECTED(4004, "NODE_ALREADY_CONNECTED", false),
    INVALID_PAYLOAD(4100, "INVALID_PAYLOAD", false),
    TASK_NOT_FOUND(4101, "TASK_NOT_FOUND", false),
    TASK_ALREADY_RUNNING(4102, "TASK_ALREADY_RUNNING", false),
    TASK_CANCELLED(4103, "TASK_CANCELLED", false),
    GPU_OOM(4200, "GPU_OOM", true),
    GPU_UNAVAILABLE(4201, "GPU_UNAVAILABLE", true),
    MEMORY_INSUFFICIENT(4202, "MEMORY_INSUFFICIENT", true),
    MODEL_DOWNLOAD_FAILED(4300, "MODEL_DOWNLOAD_FAILED", true),
    MODEL_FORMAT_UNSUPPORTED(4301, "MODEL_FORMAT_UNSUPPORTED", false),
    CHECKSUM_MISMATCH(4302, "CHECKSUM_MISMATCH", true),
    TRAINING_FAILED(4400, "TRAINING_FAILED", true),
    DATASET_INVALID(4401, "DATASET_INVALID", false),
    TRAINING_ENV_UNSUPPORTED(4402, "TRAINING_ENV_UNSUPPORTED", false),
    INFERENCE_LOAD_FAILED(4500, "INFERENCE_LOAD_FAILED", true),
    IMAGE_NSFW_BLOCKED(4501, "IMAGE_NSFW_BLOCKED", false),
    INTERNAL_ERROR(5000, "INTERNAL_ERROR", true);

    private final int code;
    private final String message;
    private final boolean retryable;

    WsErrorCode(int code, String message, boolean retryable) {
        this.code = code;
        this.message = message;
        this.retryable = retryable;
    }

    @JsonValue
    public int code() {
        return code;
    }

    public String message() {
        return message;
    }

    public boolean retryable() {
        return retryable;
    }

    @JsonCreator
    public static WsErrorCode fromCode(int code) {
        return Arrays.stream(values())
                .filter(v -> v.code == code)
                .findFirst()
                .orElseThrow(() -> new IllegalArgumentException("Unknown errorCode: " + code));
    }
}
