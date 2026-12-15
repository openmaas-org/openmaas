/*
 * AI-MaaS - AI Model as a Service Platform
 * Copyright (c) 2026 清如许 <solomonxu@163.com>
 * SPDX-License-Identifier: Apache-2.0
 */

package com.maas.assistant.app.support;

import com.maas.assistant.domain.repository.KbRepository;

import java.util.List;

/**
 * 知识库提示构建器（阶段 D）。
 *
 * <p>分层：app/support。将检索命中的知识条目组合为 system 提示片段，并做长度限制。</p>
 */
public final class KnowledgePrompt {

    /** 单条正文截断长度。 */
    private static final int MAX_ITEM_LENGTH = 400;
    /** 知识片段总长度上限。 */
    private static final int MAX_TOTAL_LENGTH = 2400;

    private KnowledgePrompt() {
    }

    /**
     * 构建知识参考片段。
     *
     * @param hits 检索命中（可空）
     * @return system 提示片段；无命中返回 null
     */
    public static String build(List<KbRepository.Hit> hits) {
        if (hits == null || hits.isEmpty()) {
            return null;
        }
        StringBuilder prompt = new StringBuilder(
                "以下是平台知识库中的相关资料，若与用户问题相关请优先据此回答，不要编造：\n");
        for (KbRepository.Hit hit : hits) {
            String line = "- " + safe(hit.title()) + "：" + truncate(safe(hit.content()), MAX_ITEM_LENGTH)
                    + "\n";
            if (prompt.length() + line.length() > MAX_TOTAL_LENGTH) {
                break;
            }
            prompt.append(line);
        }
        return prompt.toString();
    }

    private static String safe(String value) {
        return value == null ? "" : value.trim().replace('\n', ' ');
    }

    private static String truncate(String text, int max) {
        return text.length() <= max ? text : text.substring(0, max) + "…";
    }
}
