/*
 * AI-MaaS - AI Model as a Service Platform
 * Copyright (c) 2026 清如许 <solomonxu@163.com>
 * SPDX-License-Identifier: Apache-2.0
 */

package com.maas.training.app.support;

import com.maas.common.core.error.ErrorCode;
import com.maas.common.core.exception.BizException;

import java.util.Map;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/** 模板占位符渲染（{{name}}）。分层：app/support。 */
public final class PlaceholderRenderer {

    private static final Pattern PLACEHOLDER = Pattern.compile("\\{\\{\\s*([a-zA-Z0-9_]+)\\s*}}");

    private PlaceholderRenderer() {
    }

    /**
     * 渲染模板。
     *
     * @param template 模板
     * @param vars     变量
     * @return 渲染结果；模板为 null 返回 null
     * @throws BizException 未提供占位符
     */
    public static String render(String template, Map<String, String> vars) {
        if (template == null) {
            return null;
        }
        Matcher m = PLACEHOLDER.matcher(template);
        StringBuilder sb = new StringBuilder();
        while (m.find()) {
            String key = m.group(1);
            String value = vars.get(key);
            if (value == null) {
                throw new BizException(ErrorCode.INVALID_PARAM, "未解析占位符: {{" + key + "}}");
            }
            m.appendReplacement(sb, Matcher.quoteReplacement(value));
        }
        m.appendTail(sb);
        return sb.toString();
    }
}
