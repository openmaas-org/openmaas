/*
 * AI-MaaS - AI Model as a Service Platform
 * Copyright (c) 2026 清如许 <solomonxu@163.com>
 * SPDX-License-Identifier: Apache-2.0
 */

package com.maas.assistant.app.support;

import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * 敏感信息脱敏。
 *
 * <p>分层：app/support。发送给大模型前屏蔽密钥/口令等；对外展示时掩码 API Key。</p>
 */
public final class SensitiveMasker {

    /** 敏感键名（后接 : 或 = 及其值）→ 值替换为 ***。 */
    private static final Pattern SENSITIVE = Pattern.compile(
            "(?i)(api[_-]?key|password|passwd|secret|token|authorization)(\\s*[:=]\\s*)([\"']?)([^\\s\"',;)}]+)");

    private SensitiveMasker() {
    }

    /**
     * 脱敏文本中的敏感键值。
     *
     * @param text 原文，可空
     * @return 脱敏后文本
     */
    public static String mask(String text) {
        if (text == null || text.isEmpty()) {
            return text;
        }
        Matcher matcher = SENSITIVE.matcher(text);
        return matcher.replaceAll("$1$2$3***");
    }

    /**
     * 掩码展示 API Key（保留首尾便于识别）。
     *
     * @param apiKey 明文 Key，可空
     * @return 掩码字符串；无值返回空串
     */
    public static String maskApiKey(String apiKey) {
        if (apiKey == null || apiKey.isEmpty()) {
            return "";
        }
        if (apiKey.length() <= 8) {
            return "****";
        }
        return apiKey.substring(0, 4) + "****" + apiKey.substring(apiKey.length() - 4);
    }
}
