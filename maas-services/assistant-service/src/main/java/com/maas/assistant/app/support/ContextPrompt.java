/*
 * AI-MaaS - AI Model as a Service Platform
 * Copyright (c) 2026 清如许 <solomonxu@163.com>
 * SPDX-License-Identifier: Apache-2.0
 */

package com.maas.assistant.app.support;

/**
 * 上下文系统提示构建器（P1）。
 *
 * <p>分层：app/support。将页面标识与上下文 JSON 组合为 system 提示，供大模型理解平台语境。</p>
 */
public final class ContextPrompt {

    /** 上下文 JSON 截断长度。 */
    private static final int MAX_JSON_LENGTH = 2000;

    private ContextPrompt() {
    }

    /**
     * 构建 system 提示。
     *
     * @param page        页面标识，可空
     * @param contextJson 上下文 JSON，可空
     * @return system 提示；无上下文返回 null
     */
    public static String build(String page, String contextJson) {
        boolean hasPage = page != null && !page.isBlank();
        boolean hasContext = contextJson != null && !contextJson.isBlank();
        if (!hasPage && !hasContext) {
            return null;
        }
        StringBuilder prompt = new StringBuilder("你是平台内嵌助手「智伴」，请结合当前页面语境回答用户问题。");
        if (hasPage) {
            prompt.append("当前页面：").append(page).append("。");
        }
        if (hasContext) {
            prompt.append("页面上下文（JSON）：")
                    .append(truncate(contextJson, MAX_JSON_LENGTH)).append("。");
        }
        return prompt.toString();
    }

    private static String truncate(String text, int max) {
        return text.length() <= max ? text : text.substring(0, max) + "…";
    }
}
