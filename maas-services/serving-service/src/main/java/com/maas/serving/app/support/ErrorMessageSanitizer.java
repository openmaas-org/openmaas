/*
 * AI-MaaS - AI Model as a Service Platform
 * Copyright (c) 2026 清如许 <solomonxu@163.com>
 * SPDX-License-Identifier: Apache-2.0
 */

package com.maas.serving.app.support;

/**
 * 运行时错误文本清理：去掉 ANSI/终端进度帧并限制长度。
 *
 * <p>分层：app/support。用于入库与 API 出站，兼容历史脏数据。</p>
 */
public final class ErrorMessageSanitizer {

    private ErrorMessageSanitizer() {
    }

    /** 清理错误文本，保留尾部关键错误。 */
    public static String sanitize(String value, int maxLength) {
        if (value == null || value.isBlank()) {
            return "未知错误";
        }
        String text = value
                .replaceAll("\\x1B\\[[0-?]*[ -/]*[@-~]", "")
                .replaceAll("\\x1B\\][^\\x07]*(\\x07|\\x1B\\\\)", "")
                .replace('\r', '\n');
        text = text.replaceAll("(?s)transferring model.*?(?=(Error:|creating safetensors model|$))", " ");
        text = text.replaceAll("(?s)creating safetensors model.*?(?=(Error:|$))", " ");
        text = text.replaceAll("[\\p{Cntrl}&&[^\\n\\t]]", "")
                .replaceAll("[ \\t]+", " ")
                .replaceAll("\\n{2,}", "\n")
                .trim();
        if (text.length() > maxLength) {
            text = "…" + text.substring(text.length() - maxLength);
        }
        return text.isBlank() ? "未知错误" : text;
    }
}
