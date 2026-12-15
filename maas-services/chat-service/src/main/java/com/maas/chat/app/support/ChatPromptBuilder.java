/*
 * AI-MaaS - AI Model as a Service Platform
 * Copyright (c) 2026 清如许 <solomonxu@163.com>
 * SPDX-License-Identifier: Apache-2.0
 */

package com.maas.chat.app.support;

import com.maas.chat.app.port.ChatLlmMessage;
import com.maas.chat.infrastructure.persistence.po.MessagePO;

import java.util.ArrayList;
import java.util.List;

/** 对话 Prompt 组装。 */
public final class ChatPromptBuilder {

    private ChatPromptBuilder() {
    }

    /**
     * 组装 system + 历史消息。
     *
     * @param systemPrompt 角色系统提示
     * @param history      最近消息（按 seq 升序）
     * @return LLM 消息
     */
    public static List<ChatLlmMessage> build(String systemPrompt, List<MessagePO> history) {
        List<ChatLlmMessage> messages = new ArrayList<>();
        if (systemPrompt != null && !systemPrompt.isBlank()) {
            messages.add(new ChatLlmMessage("system", systemPrompt));
        }
        for (MessagePO message : history) {
            if (!Boolean.TRUE.equals(message.getSuccess())
                    || !"completed".equals(message.getStatus())
                    || message.getContent() == null
                    || message.getContent().isBlank()
                    || "system".equals(message.getRole())) {
                continue;
            }
            messages.add(new ChatLlmMessage(message.getRole(), message.getContent()));
        }
        return messages;
    }
}
