/*
 * AI-MaaS - AI Model as a Service Platform
 * Copyright (c) 2026 清如许 <solomonxu@163.com>
 * SPDX-License-Identifier: Apache-2.0
 */

package com.maas.assistant.infrastructure.persistence.converter;

import com.maas.assistant.domain.entity.Conversation;
import com.maas.assistant.infrastructure.persistence.po.ConversationPO;

/**
 * 会话实体 ↔ PO 转换器。
 *
 * <p>分层：infrastructure。</p>
 */
public final class ConversationConverter {

    private ConversationConverter() {
    }

    /**
     * PO → 领域实体。
     *
     * @param po 持久化对象
     * @return 领域实体；po 为空返回 null
     */
    public static Conversation toDomain(ConversationPO po) {
        if (po == null) {
            return null;
        }
        Conversation conversation = new Conversation();
        conversation.setId(po.getId());
        conversation.setTenantId(po.getTenantId());
        conversation.setUserId(po.getUserId());
        conversation.setTitle(po.getTitle());
        conversation.setModel(po.getModel());
        conversation.setMsgCount(po.getMsgCount());
        conversation.setLastMessageAt(po.getLastMessageAt());
        conversation.setCreatedAt(po.getCreatedAt());
        conversation.setUpdatedAt(po.getUpdatedAt());
        conversation.setVersion(po.getVersion());
        return conversation;
    }

    /**
     * 领域实体 → PO。
     *
     * @param conversation 领域实体
     * @return 持久化对象；conversation 为空返回 null
     */
    public static ConversationPO toPo(Conversation conversation) {
        if (conversation == null) {
            return null;
        }
        ConversationPO po = new ConversationPO();
        po.setId(conversation.getId());
        po.setTenantId(conversation.getTenantId());
        po.setUserId(conversation.getUserId());
        po.setTitle(conversation.getTitle());
        po.setModel(conversation.getModel());
        po.setMsgCount(conversation.getMsgCount());
        po.setLastMessageAt(conversation.getLastMessageAt());
        po.setCreatedAt(conversation.getCreatedAt());
        po.setUpdatedAt(conversation.getUpdatedAt());
        po.setVersion(conversation.getVersion());
        return po;
    }
}
