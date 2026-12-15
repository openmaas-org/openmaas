/*
 * AI-MaaS - AI Model as a Service Platform
 * Copyright (c) 2026 清如许 <solomonxu@163.com>
 * SPDX-License-Identifier: Apache-2.0
 */

package com.maas.assistant.infrastructure.persistence.repository;

import com.baomidou.mybatisplus.core.conditions.query.LambdaQueryWrapper;
import com.maas.assistant.domain.entity.Message;
import com.maas.assistant.domain.repository.MessageRepository;
import com.maas.assistant.infrastructure.persistence.converter.MessageConverter;
import com.maas.assistant.infrastructure.persistence.mapper.MessageMapper;
import com.maas.assistant.infrastructure.persistence.po.MessagePO;
import org.springframework.stereotype.Repository;

import java.util.ArrayList;
import java.util.Collections;
import java.util.List;

/**
 * 消息仓储实现（MyBatis-Plus）。
 *
 * <p>分层：infrastructure。查询按时间倒序取 N 条后在内存反转为升序返回。</p>
 */
@Repository
public class MessageRepositoryImpl implements MessageRepository {

    private final MessageMapper mapper;

    public MessageRepositoryImpl(MessageMapper mapper) {
        this.mapper = mapper;
    }

    @Override
    public List<Message> listRecent(Long conversationId, int limit) {
        return fetch(conversationId, null, limit);
    }

    @Override
    public List<Message> listBefore(Long conversationId, Long beforeId, int size) {
        return fetch(conversationId, beforeId, size);
    }

    @Override
    public Message save(Message message) {
        MessagePO po = MessageConverter.toPo(message);
        mapper.insert(po);
        message.setId(po.getId());
        return message;
    }

    private List<Message> fetch(Long conversationId, Long beforeId, int limit) {
        int cap = Math.max(1, Math.min(limit, 200));
        LambdaQueryWrapper<MessagePO> wrapper = new LambdaQueryWrapper<MessagePO>()
                .eq(MessagePO::getConversationId, conversationId)
                .lt(beforeId != null, MessagePO::getId, beforeId)
                .orderByDesc(MessagePO::getId)
                .last("LIMIT " + cap);
        List<Message> messages = new ArrayList<>(mapper.selectList(wrapper).stream()
                .map(MessageConverter::toDomain).toList());
        Collections.reverse(messages);
        return messages;
    }
}
